package dev.bluelgin.slashbladeef.client;

import java.util.ArrayDeque;
import java.util.List;

/** Opt-in bounded record of presentation routing; never changes which renderer is selected. */
final class ESCutFrameTrace {
    private static final int LIMIT=64;
    private final ArrayDeque<String> transitions=new ArrayDeque<>();
    private boolean enabled;
    private long frame;
    private Route previous;

    private record Route(int quality, boolean analytic, boolean admitted, boolean emitted,
                         boolean scene, boolean nativeMissing, boolean nativeBudget) {}

    boolean enabled() { return enabled; }

    void setEnabled(boolean enabled) {
        this.enabled=enabled;
        // Disabling freezes the capture; starting another capture resets it.
        if (enabled) clear();
    }

    void clear() {
        transitions.clear();
        previous=null;
        frame=0;
    }

    void frame(long tick,int quality,boolean analytic,int draws,int vertices,int copies,int missing,int budget) {
        if(!enabled) return;
        frame++;
        Route route=new Route(quality,analytic,draws>0,vertices>0,copies>0,missing>0,budget>0);
        if(route.equals(previous)) return;
        previous=route;
        if(transitions.size()==LIMIT) transitions.removeFirst();
        transitions.addLast("frame="+frame+" tick="+tick+" quality="+quality+" pass="+
            (vertices==0?"none":analytic?"analytic+core":"cpu+core")+" admitted="+draws+
            " vertices="+vertices+" sceneCopies="+copies+" nativeNoMarker="+missing+" nativeBudget="+budget);
    }

    List<String> history() { return List.copyOf(transitions); }
}
