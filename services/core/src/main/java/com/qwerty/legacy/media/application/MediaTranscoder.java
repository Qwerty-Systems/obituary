package com.qwerty.legacy.media.application;

import com.qwerty.legacy.media.domain.MediaRepository;
import com.qwerty.legacy.media.domain.VideoTranscodeJob;
import com.qwerty.legacy.storage.Storage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.media.transcoding.enabled", havingValue = "true", matchIfMissing = true)
class MediaTranscoder {
    private static final Logger log = LoggerFactory.getLogger(MediaTranscoder.class);
    private static final long MAX_OUTPUT_BYTES = 200L * 1024 * 1024;
    private static final Duration PROCESS_TIMEOUT = Duration.ofMinutes(15);
    private static final String SCALE_FILTER =
            "scale=w=min(1920\\,iw):h=min(1080\\,ih):force_original_aspect_ratio=decrease:force_divisible_by=2";

    private final MediaRepository media;
    private final MediaService service;
    private final Storage storage;
    private final TaskExecutor executor;
    private final AtomicBoolean running = new AtomicBoolean();

    MediaTranscoder(MediaRepository media, MediaService service, Storage storage,
            @Qualifier("mediaTranscodingExecutor") TaskExecutor executor) {
        this.media = media;
        this.service = service;
        this.storage = storage;
        this.executor = executor;
    }

    @Scheduled(fixedDelayString = "PT5S", initialDelayString = "PT5S")
    void dispatch() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    processNext();
                } finally {
                    running.set(false);
                }
            });
        } catch (TaskRejectedException e) {
            running.set(false);
            throw e;
        }
    }

    private void processNext() {
        var next = media.claimVideoTranscode();
        if (next.isEmpty()) {
            return;
        }
        VideoTranscodeJob job = next.get();
        Path directory = null;
        try {
            directory = Files.createTempDirectory("legacy-video-");
            Path input = directory.resolve("original");
            Path output = directory.resolve("normalized.mp4");
            Path ffmpegLog = directory.resolve("ffmpeg.log");
            Path probeOutput = directory.resolve("probe.txt");
            try (var stream = storage.load(job.originalStorageKey()).getInputStream()) {
                Files.copy(stream, input, StandardCopyOption.REPLACE_EXISTING);
            }
            encode(input, output, ffmpegLog);
            long size = Files.size(output);
            if (size == 0 || size >= MAX_OUTPUT_BYTES) {
                throw new IOException("Transcoded file is empty or exceeds the 200 MB processing limit");
            }
            verifyMp4(output, probeOutput);
            if (!service.storeVideoRendition(job, output, size)) {
                log.info("Video rendition not stored for media {} because it was removed or exceeded storage allowance",
                        job.mediaId());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(job, e);
        } catch (Exception e) {
            fail(job, e);
        } finally {
            deleteTemporaryDirectory(directory);
        }
    }

    private static void encode(Path input, Path output, Path logFile) throws IOException, InterruptedException {
        run(List.of("ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error", "-protocol_whitelist", "file",
                "-threads", "1", "-max_pixels", "8294400", "-i", input.toString(), "-map", "0:v:0", "-map", "0:a?",
                "-map_metadata", "-1", "-map_chapters", "-1", "-vf", SCALE_FILTER, "-c:v", "libx264",
                "-preset", "veryfast", "-crf", "26", "-pix_fmt", "yuv420p", "-threads", "2",
                "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", "-fs",
                Long.toString(MAX_OUTPUT_BYTES), "-f", "mp4", output.toString()), logFile);
    }

    private static void verifyMp4(Path output, Path probeOutput) throws IOException, InterruptedException {
        run(List.of("ffprobe", "-v", "error", "-show_entries", "format=format_name",
                "-of", "default=noprint_wrappers=1:nokey=1", output.toString()), probeOutput);
        String format = Files.readString(probeOutput, StandardCharsets.UTF_8).trim();
        if (!format.startsWith("mov,mp4")) {
            throw new IOException("Transcoded output is not an MP4 container");
        }
    }

    private static void run(List<String> command, Path output) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        if (!process.waitFor(PROCESS_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
            throw new IOException("Media processing exceeded the 15 minute limit");
        }
        if (process.exitValue() != 0) {
            String details = Files.exists(output) ? Files.readString(output, StandardCharsets.UTF_8).trim() : "";
            if (details.length() > 2000) {
                details = details.substring(details.length() - 2000);
            }
            throw new IOException("Media processing failed with exit code " + process.exitValue() + ": " + details);
        }
    }

    private void fail(VideoTranscodeJob job, Exception error) {
        try {
            media.failVideoTranscode(job.mediaId());
        } catch (RuntimeException updateError) {
            error.addSuppressed(updateError);
        }
        log.error("Video transcoding failed for media {}; original upload remains available",
                job.mediaId(), error);
    }

    private static void deleteTemporaryDirectory(Path directory) {
        if (directory == null) {
            return;
        }
        try {
            List<Path> temporaryFiles;
            try (var files = Files.list(directory)) {
                temporaryFiles = files.toList();
            }
            for (Path file : temporaryFiles) {
                Files.deleteIfExists(file);
            }
            Files.deleteIfExists(directory);
        } catch (IOException e) {
            log.warn("Could not remove temporary video processing files from {}", directory, e);
        }
    }
}
