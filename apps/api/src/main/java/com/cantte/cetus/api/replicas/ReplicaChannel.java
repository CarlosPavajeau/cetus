package com.cantte.cetus.api.replicas;

/** A Postgres channel every API replica hears, on the one connection of {@link ReplicaListener}. */
public interface ReplicaChannel {

    String channel();

    /** Gets each payload, on the listener's thread: anything slow belongs elsewhere. */
    void received(String payload);

    /** Runs each time the listener connects, for whatever was missed while it was not. */
    default void connected() {}
}
