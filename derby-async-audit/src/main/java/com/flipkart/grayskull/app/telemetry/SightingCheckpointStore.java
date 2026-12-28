package com.flipkart.grayskull.app.telemetry;

/** The id of the last {@code access_events} row flushed, kept per pod so it survives a restart. */
public interface SightingCheckpointStore {

    /** The checkpoint for the pod, 0 when there is none. */
    long load(String nodeName);

    void save(String nodeName, long logId);
}
