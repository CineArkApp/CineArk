# Preserve surviving app class names for readable crash stack traces.
-keepnames class app.cineark.tv.**

# Keep native bridge classes for Media3 FFmpeg audio decoder, spdif IEC61937 muxer, and ass-media libass renderer.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class app.cineark.tv.feature.player.audio.SpdifMuxer { *; }
-keep class com.suyashbelekar.exoplayerhdrutils.libdovi.** { *; }
-keep class androidx.media3.decoder.SimpleDecoderOutputBuffer {
    public java.nio.ByteBuffer data;
}
-keepclassmembers class androidx.media3.extractor.mkv.MatroskaExtractor {
    private androidx.media3.extractor.ExtractorOutput extractorOutput;
    private androidx.media3.common.util.ParsableByteArray subtitleSample;
}
-keep class io.github.peerless2012.ass.** { *; }

# AndroidViewModel created via reflection by default factory.
-keep class app.cineark.tv.feature.main.MainViewModel {
    public <init>(android.app.Application);
}

# Coil 3 + OkHttp 3 + Okio.
-dontwarn coil3.**
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class coil3.** { *; }
-keep interface coil3.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }

-keep class app.cineark.tv.app.InstalledClient { *; }
