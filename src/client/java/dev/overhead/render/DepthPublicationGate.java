package dev.overhead.render;

/** A parameter update is not evidence that an external renderer refreshed its depth contents. */
final class DepthPublicationGate {
    private RenderFrameStamp cleared, completed;
    private Object pass;

    void beginFrame() { cleared = null; completed = null; pass = null; }

    void cleared(RenderFrameStamp stamp, Object pass) {
        if (stamp != null && stamp.matches(stamp)) {
            completed = null;
            this.cleared = stamp;
            this.pass = pass;
        }
    }

    boolean complete(RenderFrameStamp stamp, Object pass, boolean deferred) {
        if (deferred || pass == null || cleared == null || !cleared.matches(stamp) || this.pass != pass) return false;
        completed = stamp;
        return true;
    }

    boolean completed(RenderFrameStamp current) { return completed != null && completed.matches(current); }
}
