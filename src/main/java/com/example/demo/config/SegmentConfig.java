package com.example.demo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties("app.segment")
public class SegmentConfig {

    private int size = 1000;
    private double prefetchThreshold = 0.75;
    private int maxRetries = 5;
    private long backoffInitialMs = 1000;

    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }

    public double getPrefetchThreshold() { return prefetchThreshold; }
    public void setPrefetchThreshold(double prefetchThreshold) { this.prefetchThreshold = prefetchThreshold; }

    public int getMaxRetries() { return maxRetries; }
    public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }

    public long getBackoffInitialMs() { return backoffInitialMs; }
    public void setBackoffInitialMs(long backoffInitialMs) { this.backoffInitialMs = backoffInitialMs; }
}
