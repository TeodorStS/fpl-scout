package ie.teodor.fplscout.fplclient;

import java.time.Duration;

/** Waiting, behind an interface so tests can record the waits instead of sitting through them. */
@FunctionalInterface
interface Sleeper {

    void sleep(Duration duration) throws InterruptedException;
}
