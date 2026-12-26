package app.bloodypipe;

import android.content.Context;
import android.os.Handler;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

import java.nio.ByteBuffer;
import java.util.ArrayList;

/**
 * Decodes the picture, but only while a screen is there to see it: without a surface Media3 would go on, into one of
 * its own. The sound does not wait for a picture that comes back, however long that takes.
 */
final class Eye extends MediaCodecVideoRenderer {
    /** How long the sound may run ahead of a picture on its way: a day, so without end. */
    private static final long JOINING_MS = 24 * 60 * 60 * 1000;

    /** Read into to look, never to keep. */
    private final DecoderInputBuffer none = DecoderInputBuffer.newNoDataInstance();
    /** Whether it was seen at the last look, and since when it is again: no picture from before that is shown. */
    private boolean was;
    private long since = C.TIME_UNSET;
    /** Whether the sound runs and the picture is on its way back to it. Media3 forgets that over a pause or a jump. */
    private boolean coming;

    private Eye(Builder builder) {
        super(builder);
    }

    /** What an ExoPlayer is made of, with this for the picture. */
    static DefaultRenderersFactory factory(Context context) {
        return new DefaultRenderersFactory(context) {
            @Override protected void buildVideoRenderers(Context context, int extensions, MediaCodecSelector selector, boolean fallback,
                    Handler handler, VideoRendererEventListener listener, long joining, ArrayList<Renderer> out) {
                out.add(new Eye(new Builder(context).setCodecAdapterFactory(getCodecAdapterFactory()).setMediaCodecSelector(selector)
                        .setEnableDecoderFallback(fallback).setEventHandler(handler).setEventListener(listener)
                        .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY).setAllowedJoiningTimeMs(JOINING_MS)));
            }
        };
    }

    /**
     * Unseen, nothing is decoded. The decoder stays as long as it can go on from where it is: a new one can only begin at
     * a whole picture, and one back after a moment would show the next of those, seconds ahead of the sound. Once such a
     * picture has gone by, or the film is over, the decoder is let go.
     */
    @Override public void render(long position, long now) throws ExoPlaybackException {
        boolean seen = Playback.isSeen();
        if (seen && !was) {
            since = position;
            coming = getState() == STATE_STARTED;
        }
        was = seen;
        if (!seen && getCodec() != null) {
            // The last pictures may be in the decoder already, and not have been due yet.
            if (skipSource(position) == 0 && !(over() && position > getLargestQueuedPresentationTimeUs())) return;
            releaseCodec();
        }
        super.render(position, now);
        // Without a decoder Media3 only looks at what comes. That it is over it has to have read: else the film would never
        // end, and neither begin again nor let the next of a queue come.
        if (!seen && over()) look(0);
    }

    /** Whether nothing more comes. */
    private boolean over() throws ExoPlaybackException {
        look(SampleStream.FLAG_PEEK);
        return none.isEndOfStream();
    }

    private void look(int how) throws ExoPlaybackException {
        none.clear();
        FormatHolder format = getFormatHolder();
        if (readSource(format, none, how | SampleStream.FLAG_OMIT_SAMPLE_DATA) == C.RESULT_FORMAT_READ) onInputFormatChanged(format);
    }

    @Override protected boolean processOutputBuffer(long position, long now, MediaCodecAdapter codec, ByteBuffer buffer, int index, int flags,
            int samples, long time, boolean unshown, boolean last, Format format) throws ExoPlaybackException {
        return super.processOutputBuffer(position, now, codec, buffer, index, flags, samples, time, unshown || since != C.TIME_UNSET && time < since,
                last, format);
    }

    @Override protected void onPositionReset(long position, boolean joining, boolean whole) throws ExoPlaybackException {
        since = C.TIME_UNSET;
        coming = false;
        super.onPositionReset(position, joining, whole);
    }

    @Override protected boolean shouldInitCodec(MediaCodecInfo codec) {
        return Playback.isSeen() && super.shouldInitCodec(codec);
    }

    @Override protected void onStopped() {
        coming = false;
        super.onStopped();
    }

    /** Unseen there is no picture to wait for, and one that comes back is not waited for either. */
    @Override public boolean isReady() {
        boolean ready = super.isReady();
        if (ready && getCodec() != null) coming = false;
        return ready || coming || !was;
    }
}
