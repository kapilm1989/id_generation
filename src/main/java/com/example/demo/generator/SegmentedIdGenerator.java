package com.example.demo.generator;

import com.example.demo.exception.ServiceUnavailableException;
import com.example.demo.model.PartyIdCounter;
import com.example.demo.repository.MongoMapper;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Segment-based ID generator for a single PartyType.
 * Uses the raw MongoDB driver for atomic counter increments.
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
    private final MongoCollection<Document> countersCollection;
    private final ExecutorService asyncExecutor;

    private volatile boolean ready = false;

    public SegmentedIdGenerator(String partyType,
                                int segmentSize,
                                double prefetchThreshold,
                                int maxRetries,
                                long backoffInitialMs,
                                MongoDatabase mongoDatabase) {
        this.partyType = partyType;
        this.segmentSize = segmentSize;
        this.prefetchThreshold = prefetchThreshold;
        this.maxRetries = maxRetries;
        this.backoffInitialMs = backoffInitialMs;
        this.countersCollection = mongoDatabase.getCollection("party_id_counters");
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

    public long nextId() {
        if (!ready) {
            throw new ServiceUnavailableException("ID generator for " + partyType + " is not yet ready");
        }
        while (true) {
            long value = currentSegment.nextValue();
            if (value != -1L) {
                if (currentSegment.usedFraction() >= prefetchThreshold && !prefetchInProgress.get()) {
                    triggerPrefetch();
                }
                return value;
            }
            switchSegment();
        }
    }

    private void switchSegment() {
        boolean needsPrefetch = false;
        synchronized (this) {
            if (currentSegment.usedFraction() < 1.0) return;

            if (!prefetchInProgress.get() && nextSegment == null) {
                triggerPrefetch();
            }
            while (nextSegment == null) {
                try {
                    wait(100);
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
        if (needsPrefetch) triggerPrefetch();
    }

    private void triggerPrefetch() {
        if (!prefetchInProgress.compareAndSet(false, true)) return;
        asyncExecutor.submit(() -> {
            try {
                Segment fetched = fetchNewSegment();
                synchronized (this) {
                    nextSegment = fetched;
                    notifyAll();
                }
            } catch (Exception e) {
                log.error("Failed to prefetch next segment for partyType={}", partyType, e);
                synchronized (this) { notifyAll(); }
            } finally {
                prefetchInProgress.set(false);
            }
        });
    }

    Segment fetchNewSegment() {
        Exception lastException = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            if (attempt > 0) {
                long delay = backoffInitialMs * (1L << (attempt - 1));
                try { Thread.sleep(delay); }
                catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new ServiceUnavailableException("Interrupted during backoff for partyType=" + partyType);
                }
            }
            try {
                Document result = countersCollection.findOneAndUpdate(
                        Filters.eq("partyType", partyType),
                        Updates.inc("currentValue", (long) segmentSize),
                        new FindOneAndUpdateOptions()
                                .upsert(true)
                                .returnDocument(ReturnDocument.AFTER)
                );
                if (result == null) {
                    throw new ServiceUnavailableException("findOneAndUpdate returned null for partyType=" + partyType);
                }
                PartyIdCounter counter = MongoMapper.toPartyIdCounter(result);
                long newValue = counter.getCurrentValue();
                return new Segment(newValue - segmentSize, newValue);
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

    public String getPartyType() { return partyType; }
    public boolean isReady() { return ready; }

    public double currentUtilisation() {
        Segment seg = currentSegment;
        return seg != null ? seg.usedFraction() : 0.0;
    }

    public boolean isNextSegmentReady() { return nextSegment != null; }
}
