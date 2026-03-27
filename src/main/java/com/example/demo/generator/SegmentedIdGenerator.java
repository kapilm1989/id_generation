package com.example.demo.generator;

import com.example.demo.exception.ServiceUnavailableException;
import com.example.demo.model.PartyIdCounter;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Prototype-scoped segment-based ID generator for a single PartyType.
 * One instance is created per PartyType by {@link SegmentedIdGeneratorFactory}.
 */
public class SegmentedIdGenerator {

    private static final Logger log = LoggerFactory.getLogger(SegmentedIdGenerator.class);

    private volatile Segment currentSegment;
    private volatile Segment nextSegment;
    private final AtomicBoolean prefetchInProgress = new AtomicBoolean(false);

    private final String partyType;
    private final int segmentSize;
    private final double prefetchThreshold;
    private final int maxRetries;
    private final long backoffInitialMs;
    private final MongoTemplate mongoTemplate;
    private final ExecutorService asyncExecutor;

    private volatile boolean ready = false;

    public SegmentedIdGenerator(String partyType,
                                int segmentSize,
                                double prefetchThreshold,
                                int maxRetries,
                                long backoffInitialMs,
                                MongoTemplate mongoTemplate) {
        this.partyType = partyType;
        this.segmentSize = segmentSize;
        this.prefetchThreshold = prefetchThreshold;
        this.maxRetries = maxRetries;
        this.backoffInitialMs = backoffInitialMs;
        this.mongoTemplate = mongoTemplate;
        this.asyncExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "prefetch-" + partyType);
            t.setDaemon(true);
            return t;
        });
    }

    @PostConstruct
    public void init() {
        Segment segment = fetchNewSegment();
        this.currentSegment = segment;
        this.ready = true;
        triggerPrefetch();
    }

    /**
     * Returns the next available ID from the current segment.
     *
     * @throws ServiceUnavailableException if the generator is not yet ready
     */
    public long nextId() {
        if (!ready) {
            throw new ServiceUnavailableException("ID generator for " + partyType + " is not yet ready");
        }

        while (true) {
            long value = currentSegment.nextValue();
            if (value != -1L) {
                // Check if we should trigger a prefetch
                if (currentSegment.usedFraction() >= prefetchThreshold && !prefetchInProgress.get()) {
                    triggerPrefetch();
                }
                return value;
            }
            // Segment exhausted — switch to next, then loop back to claim a value
            switchSegment();
        }
    }

    /**
     * Atomically promotes nextSegment to currentSegment.
     * Blocks if nextSegment is not yet available.
     * Re-checks whether the current segment is still exhausted before switching,
     * since another thread may have already performed the switch.
     */
    private void switchSegment() {
        boolean needsPrefetch = false;
        synchronized (this) {
            // Re-check: another thread may have already switched the segment.
            // usedFraction < 1.0 means values remain in the current segment.
            if (currentSegment.usedFraction() < 1.0) {
                return;
            }

            // Ensure a prefetch is in flight before we start waiting
            if (!prefetchInProgress.get() && nextSegment == null) {
                triggerPrefetch();
            }

            // Timed wait loop — avoids blocking forever on a missed notify
            while (nextSegment == null) {
                try {
                    wait(100);
                    // Re-trigger if prefetch failed silently and nextSegment is still null
                    if (nextSegment == null && !prefetchInProgress.get()) {
                        triggerPrefetch();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ServiceUnavailableException("Interrupted while waiting for next segment");
                }
            }

            currentSegment = nextSegment;
            nextSegment = null;
            needsPrefetch = true;
        }
        // Trigger prefetch OUTSIDE the synchronized block to avoid deadlock:
        // triggerPrefetch() submits a task that will itself acquire synchronized(this).
        if (needsPrefetch) {
            triggerPrefetch();
        }
    }

    /**
     * Triggers an async prefetch of the next segment, guarded by a CAS flag.
     */
    private void triggerPrefetch() {
        if (!prefetchInProgress.compareAndSet(false, true)) {
            return; // already in progress
        }

        asyncExecutor.submit(() -> {
            try {
                Segment fetched = fetchNewSegment();
                synchronized (this) {
                    nextSegment = fetched;
                    notifyAll();
                }
            } catch (Exception e) {
                log.error("Failed to prefetch next segment for partyType={}", partyType, e);
                synchronized (this) {
                    notifyAll();
                }
            } finally {
                prefetchInProgress.set(false);
            }
        });
    }

    /**
     * Fetches a new segment from MongoDB using an atomic findAndModify with upsert.
     * Retries with exponential backoff on failure.
     *
     * @return the newly reserved Segment
     * @throws ServiceUnavailableException if all retries are exhausted
     */
    Segment fetchNewSegment() {
        Exception lastException = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0) {
                long delay = backoffInitialMs * (1L << (attempt - 1));
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new ServiceUnavailableException("Interrupted during backoff for partyType=" + partyType);
                }
            }

            try {
                Query query = Query.query(Criteria.where("partyType").is(partyType));
                Update update = new Update().inc("currentValue", segmentSize);
                FindAndModifyOptions options = FindAndModifyOptions.options().upsert(true).returnNew(true);

                PartyIdCounter counter = mongoTemplate.findAndModify(query, update, options, PartyIdCounter.class);

                if (counter == null) {
                    throw new ServiceUnavailableException("findAndModify returned null for partyType=" + partyType);
                }

                long newValue = counter.getCurrentValue();
                long segStart = newValue - segmentSize;
                long segEnd = newValue;

                return new Segment(segStart, segEnd);

            } catch (ServiceUnavailableException e) {
                throw e;
            } catch (Exception e) {
                lastException = e;
                log.warn("Segment fetch attempt {}/{} failed for partyType={}: {}",
                        attempt + 1, maxRetries + 1, partyType, e.getMessage());
            }
        }

        throw new ServiceUnavailableException(
                "All " + (maxRetries + 1) + " segment fetch attempts failed for partyType=" + partyType,
                lastException);
    }

    public String getPartyType() {
        return partyType;
    }

    public boolean isReady() {
        return ready;
    }

    /**
     * Returns the current segment utilisation fraction, or 0.0 if not ready.
     */
    public double currentUtilisation() {
        Segment seg = currentSegment;
        return seg != null ? seg.usedFraction() : 0.0;
    }

    /**
     * Returns true if the next segment is already prefetched and available.
     */
    public boolean isNextSegmentReady() {
        return nextSegment != null;
    }
}
