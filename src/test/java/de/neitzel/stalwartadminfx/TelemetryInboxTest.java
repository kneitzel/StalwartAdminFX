package de.neitzel.stalwartadminfx;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/** Exercises bounded frame buffering and FX callback scheduling for live telemetry. */
class TelemetryInboxTest {
    /** Creates the fixture for one live telemetry buffering test. */
    TelemetryInboxTest() {}

    /** Floods the inbox, checks its retained tail and gap marker, then closes it before a queued callback runs. */
    @Test void boundsQueuedFxTasksAndFramesAndDropsCallbacksAfterClosure() {
        var scheduled=new ArrayList<Runnable>();
        var seen=new ArrayList<Integer>();
        var gaps=new ArrayList<Boolean>();
        var inbox=new TelemetryInbox<Integer>(2,scheduled::add,(lost,frames)->{gaps.add(lost); seen.addAll(frames);});
        for(int i=0;i<10000;i++)inbox.offer(i);
        assertEquals(1,scheduled.size());
        scheduled.removeFirst().run();
        assertEquals(List.of(9998,9999),seen);
        assertEquals(List.of(true),gaps);
        inbox.offer(10000);inbox.close();inbox.offer(10001);
        scheduled.removeFirst().run();
        assertTrue(scheduled.isEmpty());assertEquals(2,seen.size());
    }
}
