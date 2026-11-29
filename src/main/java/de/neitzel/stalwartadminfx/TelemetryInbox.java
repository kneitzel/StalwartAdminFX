package de.neitzel.stalwartadminfx;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Bounded handoff from one sequential HTTP event subscription to the JavaFX thread.
 * @param <T> immutable observation frame type
 */
final class TelemetryInbox<T> {
    private final ArrayDeque<T> waiting = new ArrayDeque<>();
    private final Consumer<Runnable> dispatch;
    private final BiConsumer<Boolean,List<T>> accept;
    private boolean scheduled, lost, closed;
    private final int limit;

    /**
     * Configures the queue owned by one profile and subscription generation.
     * @param limit maximum number of retained frames
     * @param dispatch FX-thread dispatcher
     * @param accept handles the gap indicator and ordered surviving frames on the FX thread
     */
    TelemetryInbox(int limit, Consumer<Runnable> dispatch, BiConsumer<Boolean,List<T>> accept) {
        if(limit<=0) throw new IllegalArgumentException("Expected a positive frame limit");
        this.limit=limit; this.dispatch=dispatch; this.accept=accept;
    }

    /**
     * Retains the latest frames, scheduling at most one pending drain.
     * @param frame validated observation emitted by the source
     */
    synchronized void offer(T frame) {
        if(closed)return;
        if(waiting.size()==limit){waiting.removeFirst();lost=true;}
        waiting.addLast(frame);
        if(!scheduled){scheduled=true; dispatch.accept(this::drain);}
    }

    /** Delivers surviving frames in order. Called on the FX thread before a terminal observation. */
    void drain() {
        List<T> frames;
        boolean gap;
        synchronized(this){
            if(closed || waiting.isEmpty())return;
            frames=List.copyOf(waiting); waiting.clear();
            gap=lost;lost=false;scheduled=false;
        }
        accept.accept(gap, frames);
    }

    /** Releases retained frames and rejects late callbacks from the old subscription. */
    synchronized void close(){closed=true;waiting.clear();}
}
