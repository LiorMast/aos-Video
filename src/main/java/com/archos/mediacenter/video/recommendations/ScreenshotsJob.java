// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.recommendations;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import androidx.preference.PreferenceManager;

import com.archos.filecorelibrary.FileUtils;
import com.archos.filecorelibrary.MetaFile2;
import com.archos.mediacenter.filecoreextension.upnp2.MetaFileFactoryWithUpnp;
import com.archos.mediacenter.filecoreextension.upnp2.RawListerFactoryWithUpnp;
import com.archos.medialib.AndroidMediaMetadataRetriever;
import com.archos.medialib.IMediaMetadataRetriever;
import com.archos.medialib.MediaFactory;
import com.archos.mediaprovider.video.VideoProvider;
import com.archos.mediaprovider.video.VideoStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Looks at the thumbnails of the library videos that it has not looked at yet (PictureModel), takes the
 * screenshots of the videos that have none yet (SavedScreenshots), then listens to the ones it has not
 * listened to yet (Sounds), while the device is charging and the network costs nothing, whether
 * the app is open or not. It waits while something is playing. NewVideosJob does the same for the newest
 * videos on battery. Both run in a process of their own (AndroidManifest.xml), which a damaged video may
 * end, one after the other; no other process writes these files.
 */
public class ScreenshotsJob extends JobService implements SavedScreenshots.Source {

    private static final Logger log = LoggerFactory.getLogger(ScreenshotsJob.class);

    private static final int JOB_ID = 1; // NetworkScannerUtil has 0, NewVideosJob 2
    // Android ends a job after 10 minutes: this one goes on in a next one
    private static final long TURN_MS = 9 * 60_000;
    // until it looks for new videos, or for a server that was in trouble. Up to twice that while the screen is off
    private static final long LATER_MS = 3600_000;
    // until it goes on after it ended the process. That took 6 seconds once: a job that starts before is lost
    // with it, and then waits for Android
    private static final long RESTART_MS = 30_000;
    // one video that takes longer than that hangs
    private static final long MAX_VIDEO_MS = 60_000;
    private static final long PLAYING_CHECK_MS = 10_000;
    // more than that hardly saves time any more
    private static final int AT_ONCE = 3;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    // the thread at work; one that was stopped may still be at its last video
    private volatile Thread mTurn;
    // whether the server gave anything of a video in this turn
    private volatile boolean mAnswered;
    private final SavedScreenshots.Source mSounds = new SavedScreenshots.Source() {
        @Override
        public byte[] take(String path) {
            return read(path, ScreenshotsJob.this::listenTo);
        }

        @Override
        public String findMissing(String path) {
            return ScreenshotsJob.this.findMissing(path);
        }
    };

    /** Has the jobs run once they can, except one that is waiting for that or running already. */
    public static void schedule(Context context) {
        scheduleIfNone(context, in(context, 0).build());
        // before, a job can't wait for a change nor for the battery
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) scheduleIfNone(context, NewVideosJob.in(context, 0).build());
    }

    private static void scheduleIfNone(Context context, JobInfo job) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        for (JobInfo pending : scheduler.getAllPendingJobs()) if (pending.getId() == job.getId()) return;
        scheduler.schedule(job);
    }

    final void schedule(JobInfo.Builder job) {
        getSystemService(JobScheduler.class).schedule(job.build());
    }

    private static JobInfo.Builder in(Context context, long delayMs) {
        return in(context, delayMs, JOB_ID, ScreenshotsJob.class).setRequiresCharging(true);
    }

    static JobInfo.Builder in(Context context, long delayMs, int id, Class<? extends ScreenshotsJob> job) {
        return new JobInfo.Builder(id, new ComponentName(context, job))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setMinimumLatency(delayMs)
                .setPersisted(true)
                // after a video ended the process, or the cable was pulled out
                .setBackoffCriteria(JobInfo.DEFAULT_INITIAL_BACKOFF_MILLIS, JobInfo.BACKOFF_POLICY_LINEAR);
    }

    /** @return this job, in that time */
    JobInfo.Builder in(long delayMs) {
        return in(this, delayMs);
    }

    /** @return the sizes of the videos to read, by path, the newest first */
    Map<String, Long> readVideos() {
        return readVideos(this);
    }

    /**
     * Ends this turn and schedules the next one.
     * @param goOn whether there is more to do right away
     */
    void finish(JobParameters params, boolean goOn) {
        jobFinished(params, false);
        // on the main thread, after the end of this one was told there
        mHandler.post(() -> schedule(in(goOn ? 0 : LATER_MS)));
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        mTurn = new Thread(() -> {
            boolean goOn = run();
            if (!isStopped(Thread.currentThread())) finish(params, goOn); // else it comes back by itself
        }, "Screenshots");
        mTurn.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        mTurn = null;
        return true;
    }

    // asked from the threads that read the videos too
    private boolean isStopped(Thread turn) {
        return turn != mTurn;
    }

    /** @return whether there is more to do right away */
    private boolean run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        synchronized (ScreenshotsJob.class) { // one after the other
            return takeTurn();
        }
    }

    private boolean takeTurn() {
        Thread turn = Thread.currentThread();
        long start = SystemClock.elapsedRealtime();
        int[] videos = {0};
        try {
            BooleanSupplier goOn = () -> {
                waitWhilePlaying(turn, start);
                boolean more = !isStopped(turn) && SystemClock.elapsedRealtime() - start < TURN_MS;
                if (more) videos[0]++;
                return more;
            };
            Map<String, Long> all = readVideos();
            lookAtThumbnails(all, goOn);
            SavedScreenshots screenshots = new SavedScreenshots(getFolder(this));
            screenshots.take(all, this, goOn, AT_ONCE);
            all.keySet().removeIf(screenshots::isMissing); // they would be looked for once more
            Sounds.saved(getFolder(this)).take(all, mSounds, goOn, AT_ONCE);
            // the next turn waits for the network
            boolean more = SystemClock.elapsedRealtime() - start >= TURN_MS || !hasNetwork();
            if (log.isDebugEnabled()) log.debug("run: {} videos in {} ms, more {}", videos[0],
                    SystemClock.elapsedRealtime() - start, more);
            return more;
        } catch (IOException | RuntimeException e) {
            log.warn("run: later", e);
            return false;
        }
    }

    /** Where the model doesn't work, the videos are compared without what it sees. */
    private void lookAtThumbnails(Map<String, Long> videos, BooleanSupplier goOn) {
        Map<String, File> thumbnails = Thumbnails.byPath(this);
        Map<String, Long> having = new LinkedHashMap<>(videos);
        having.keySet().retainAll(thumbnails.keySet());
        try (PictureModel model = new PictureModel(this)) {
            PictureModel.saved(getFolder(this)).take(having, new Thumbnails(thumbnails, model), goOn, AT_ONCE);
        } catch (IOException e) {
            log.warn("lookAtThumbnails: on with the videos", e);
        }
    }

    /** @return false also while Android keeps the network from the app: on battery, soon after the screen went off */
    @SuppressWarnings("deprecation") // getActiveNetwork() gives the network even then if there is a VPN
    private boolean hasNetwork() {
        NetworkInfo network = getSystemService(ConnectivityManager.class).getActiveNetworkInfo();
        return network != null && network.isConnected();
    }

    private void waitWhilePlaying(Thread turn, long start) {
        AudioManager audio = getSystemService(AudioManager.class);
        while (audio.isMusicActive() && !isStopped(turn) && SystemClock.elapsedRealtime() - start < TURN_MS)
            SystemClock.sleep(PLAYING_CHECK_MS);
    }

    static File getFolder(Context context) {
        return new File(context.getFilesDir(), "category_suggestions");
    }

    /** @return the sizes of the videos that may be read, by path, the newest first */
    static Map<String, Long> readVideos(Context context) {
        return readVideos(context, Integer.MAX_VALUE);
    }

    static Map<String, Long> readVideos(Context context, int max) {
        boolean remote = PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(VideoProvider.PREFERENCE_CREATE_REMOTE_THUMBS, false);
        Map<String, Long> videos = new LinkedHashMap<>();
        try (Cursor c = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[]{VideoStore.MediaColumns.DATA, VideoStore.MediaColumns.SIZE}, null, null,
                VideoStore.MediaColumns.DATE_ADDED + " DESC")) {
            while (c != null && videos.size() < max && c.moveToNext()) {
                String path = c.getString(0);
                if (path != null && (remote || FileUtils.isLocal(Uri.parse(path)))) videos.put(path, c.getLong(1));
            }
        }
        return videos;
    }

    @Override
    public byte[] take(String path) {
        return read(path, this::takeScreenshots);
    }

    /** Reads a video, for MAX_VIDEO_MS at most. */
    private byte[] read(String path, Function<String, byte[]> reader) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        Runnable giveUp = this::giveUp;
        mHandler.postDelayed(giveUp, MAX_VIDEO_MS);
        try {
            return reader.apply(path);
        } finally {
            mHandler.removeCallbacks(giveUp);
        }
    }

    private byte[] takeScreenshots(String path) {
        // twice as fast, since it opens the video once for all of them
        byte[] values = take(new AndroidMediaMetadataRetriever(), path);
        return values != null ? values : take(MediaFactory.createMetadataRetriever(this), path);
    }

    /** @return what the video sounds like, or null if it can't be read */
    byte[] listenTo(String path) {
        try (FileSource file = FileSource.open(this, path)) {
            mAnswered = true;
            return Sounds.of(SoundBands.read(file));
        } catch (IOException | RuntimeException e) {
            if (log.isDebugEnabled()) log.debug("listenTo: can't be read", e);
            return null;
        }
    }

    /** Nothing else stops a reader that hangs. The video is then known as one that ended the process. */
    void giveUp() {
        log.warn("giveUp: a video hangs, the process ends");
        // left to the system, it may take an hour to start again while the screen is off: only a deadline wakes
        // the device up. If nothing came from the server before, it is the one that hangs
        schedule(mAnswered ? in(RESTART_MS).setOverrideDeadline(RESTART_MS) : in(LATER_MS));
        Process.killProcess(Process.myPid());
    }

    private byte[] take(IMediaMetadataRetriever retriever, String path) {
        try {
            if (FileUtils.isLocal(Uri.parse(path))) retriever.setDataSource(path);
            else retriever.setDataSource(path, Collections.emptyMap());
            // the first thing that has to be read: avos takes any data source
            if (retriever.extractMetadata(IMediaMetadataRetriever.METADATA_KEY_DURATION) != null) mAnswered = true;
            return Screenshots.take(retriever);
        } catch (RuntimeException e) {
            if (log.isDebugEnabled()) log.debug("take: can't be read", e);
            return null;
        } finally {
            try {
                retriever.release();
            } catch (IOException | RuntimeException e) {
                log.warn("take: not released", e);
            }
        }
    }

    @Override
    public String findMissing(String path) {
        String missing = null;
        for (String part = path; part != null && !isThere(part); part = getFolder(part)) missing = part;
        return missing;
    }

    /** @return the folder that is in, or null for a share */
    private static String getFolder(String path) {
        String folder = path.substring(0, path.lastIndexOf('/', path.length() - 2) + 1);
        return Uri.parse(folder).getPathSegments().isEmpty() ? null : folder;
    }

    private static boolean isThere(String path) {
        Uri uri = Uri.parse(path);
        if (FileUtils.isLocal(uri)) return new File(path).exists();
        try {
            // jcifs takes every share for one that is there
            if (path.endsWith("/") && uri.getPathSegments().size() == 1)
                return RawListerFactoryWithUpnp.getRawListerForUrl(uri).getFileList() != null;
            MetaFile2 file = MetaFileFactoryWithUpnp.getMetaFileForUrl(uri);
            return file != null && (file.isFile() || file.isDirectory());
        } catch (Exception e) { // whatever the protocol throws
            if (log.isDebugEnabled()) log.debug("isThere: no", e);
            return false;
        }
    }
}
