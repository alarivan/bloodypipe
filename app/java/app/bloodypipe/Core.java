package app.bloodypipe;

/** Blood ({@code android/exports.blood}). Only {@link Brain}'s thread calls it. */
final class Core {
    static {
        System.loadLibrary("bloodypipe");
    }

    private Core() {}

    static native long open();

    /** Takes an event (JSON) and the answer it brings, if any; returns the frame to show (JSON). */
    static native byte[] step(long app, byte[] event, byte[] body);
}
