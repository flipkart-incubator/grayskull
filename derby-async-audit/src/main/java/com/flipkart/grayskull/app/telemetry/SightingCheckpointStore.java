package com.flipkart.grayskull.app.telemetry;

/** The id of the last {@code access_events} row flushed, per pod. */
public interface SightingCheckpointStore {

    /** 0 when there is none. */
    long load(String nodeName);

    void save(String nodeName, long logId);
}
