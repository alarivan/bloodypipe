package app.bloodypipe;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.TimestampAdjuster;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory;
import androidx.media3.exoplayer.hls.HlsExtractorFactory;
import androidx.media3.exoplayer.hls.HlsMediaChunkExtractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ForwardingExtractorOutput;
import androidx.media3.extractor.ForwardingTrackOutput;
import androidx.media3.extractor.TrackOutput;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * One clock for the two sources of a video. Each would count from the first piece it reads, again after every jump, and a
 * picture's piece begins with a time some frames before the first that is shown: up to a tenth of a second late against
 * the sound. So the first to read says for both how its times become the video's, and that stays.
 */
final class Clock implements HlsExtractorFactory {
    /** Further off than this (us), a piece has times of its own, as after a break in the stream: it keeps them. */
    private static final long OTHER = 1_000_000;

    private final HlsExtractorFactory made = new DefaultHlsExtractorFactory();
    private long offset = C.TIME_UNSET;

    /** The video's time for {@code time}, which {@code own} made one of its source. */
    private synchronized long right(long time, TimestampAdjuster own) {
        long from = own.getTimestampOffsetUs();
        // It said nothing: the piece has no times but its place in the list.
        if (from == C.TIME_UNSET) return time;
        if (offset == C.TIME_UNSET) offset = from;
        return Math.abs(offset - from) < OTHER ? time + offset - from : time;
    }

    // What the source asks of its factory: subtitles made ready while they are fetched, which is all the player shows.

    @Override public HlsExtractorFactory experimentalParseSubtitlesDuringExtraction(boolean on) {
        made.experimentalParseSubtitlesDuringExtraction(on);
        return this;
    }

    @Override public HlsExtractorFactory experimentalSetCodecsToParseWithinGopSampleDependencies(int codecs) {
        made.experimentalSetCodecsToParseWithinGopSampleDependencies(codecs);
        return this;
    }

    @Override public Format getOutputTextFormat(Format format) {
        return made.getOutputTextFormat(format);
    }

    @Override public HlsMediaChunkExtractor createExtractor(Uri uri, Format format, List<Format> captions, TimestampAdjuster times,
            Map<String, List<String>> headers, ExtractorInput input, PlayerId player) throws IOException {
        return new Timed(made.createExtractor(uri, format, captions, times, headers, input, player), times);
    }

    private final class Timed implements HlsMediaChunkExtractor {
        private final HlsMediaChunkExtractor made;
        private final TimestampAdjuster own;

        Timed(HlsMediaChunkExtractor made, TimestampAdjuster own) {
            this.made = made;
            this.own = own;
        }

        @Override public void init(ExtractorOutput to) {
            made.init(new ForwardingExtractorOutput(to) {
                @Override public TrackOutput track(int id, int type) {
                    return new ForwardingTrackOutput(super.track(id, type)) {
                        @Override public void sampleMetadata(long time, int flags, int size, int offset, CryptoData crypto) {
                            super.sampleMetadata(right(time, own), flags, size, offset, crypto);
                        }
                    };
                }
            });
        }

        @Override public boolean read(ExtractorInput input) throws IOException {
            return made.read(input);
        }

        @Override public boolean isPackedAudioExtractor() {
            return made.isPackedAudioExtractor();
        }

        @Override public boolean isReusable() {
            return made.isReusable();
        }

        @Override public HlsMediaChunkExtractor recreate() {
            return new Timed(made.recreate(), own);
        }

        @Override public void onTruncatedSegmentParsed() {
            made.onTruncatedSegmentParsed();
        }
    }
}
