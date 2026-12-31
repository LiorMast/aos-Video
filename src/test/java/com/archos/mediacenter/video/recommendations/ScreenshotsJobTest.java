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

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.os.Process;

import androidx.preference.PreferenceManager;

import com.archos.mediaprovider.video.VideoOpenHelper;
import com.archos.mediaprovider.video.VideoProvider;
import com.archos.mediaprovider.video.VideoStore;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.util.DataSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, shadows = ScreenshotsJobTest.ShadowSoundBands.class)
public class ScreenshotsJobTest {

    /** Instead of the native reader: a video has sound if there is anything in its file. */
    @Implements(SoundBands.class)
    public static class ShadowSoundBands {
        @Implementation
        protected static void __staticInitializer__() {
            // no native library here
        }

        @Implementation
        protected static byte[] read(FileSource file) {
            byte[] bands = new byte[file.size == 0 ? 0 : 720 * SoundBands.COUNT];
            Arrays.fill(bands, (byte) 150);
            return bands;
        }
    }

    /** Instead of the model, which doesn't run here: it sees how wide the picture is. */
    @Implements(PictureModel.class)
    public static class ShadowPictureModel {
        @Implementation
        protected void __constructor__(Context context) {
            // nothing to open
        }

        @Implementation
        protected byte[] see(Bitmap bitmap) {
            byte[] seen = new byte[PictureModel.LENGTH];
            Arrays.fill(seen, (byte) bitmap.getWidth());
            return seen;
        }

        @Implementation
        protected void close() {
            // nothing to close
        }
    }

    /** One that opens but doesn't work. */
    @Implements(PictureModel.class)
    public static class ShadowBrokenModel extends ShadowPictureModel {
        @Implementation
        @Override
        protected byte[] see(Bitmap bitmap) {
            throw new IllegalStateException("for the test");
        }
    }

    @Rule
    public final TestLibrary mLibrary = new TestLibrary();
    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();
    private Context mContext;

    @Before
    public void setUp() {
        mContext = mLibrary.context;
    }

    private void setRemoteThumbnails(boolean create) {
        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .putBoolean(VideoProvider.PREFERENCE_CREATE_REMOTE_THUMBS, create).commit();
    }

    private void add(long id, String path, long added) {
        ContentValues values = new ContentValues();
        values.put(VideoStore.Video.VideoColumns._ID, id);
        values.put(VideoStore.MediaColumns.DATA, path);
        values.put(VideoStore.MediaColumns.SIZE, id);
        values.put(VideoStore.MediaColumns.DATE_ADDED, added);
        values.put("media_type", 3);
        values.put("volume_hidden", 0);
        mLibrary.db.insertOrThrow(VideoOpenHelper.FILES_TABLE_NAME, null, values);
    }

    @Test
    public void itRunsWhileChargingWithoutPayingForTheNetwork() {
        ScreenshotsJob.schedule(mContext);
        List<JobInfo> jobs = getJobs();
        assertEquals(1, jobs.size());
        assertTrue(jobs.get(0).isRequireCharging());
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, jobs.get(0).getNetworkType());
        assertTrue("also after the device started again", jobs.get(0).isPersisted());
        assertEquals("a few videos in a row that end the process don't stop it for hours",
                JobInfo.BACKOFF_POLICY_LINEAR, jobs.get(0).getBackoffPolicy());
        // scheduling it again would stop the one that is running
        ScreenshotsJob.schedule(mContext);
        assertEquals(jobs.get(0), getJobs().get(0));
    }

    @Test
    public void theNewestVideosComeFirst() {
        setRemoteThumbnails(true);
        add(1, "smb://nas/videos/old.mp4", 1000);
        add(2, "/storage/new.mp4", 3000);
        add(3, "smb://nas/videos/newer than old.mp4", 2000);
        assertEquals(Arrays.asList("/storage/new.mp4", "smb://nas/videos/newer than old.mp4", "smb://nas/videos/old.mp4"),
                new ArrayList<>(ScreenshotsJob.readVideos(mContext).keySet()));
        assertEquals(2L, (long) ScreenshotsJob.readVideos(mContext).get("/storage/new.mp4"));
    }

    @Test
    public void theVideosOnTheNetworkAreReadOnlyIfTheirThumbnailsMayBeMade() {
        add(1, "smb://nas/videos/a.mp4", 1000);
        add(2, "/storage/b.mp4", 1000);
        assertEquals(Collections.singleton("/storage/b.mp4"), ScreenshotsJob.readVideos(mContext).keySet());
        setRemoteThumbnails(true);
        assertEquals(2, ScreenshotsJob.readVideos(mContext).size());
    }

    @Test
    public void nothingIsTakenWhileSomethingPlays() throws Exception {
        addReadable(2);
        shadowOf(mContext.getSystemService(AudioManager.class)).setIsMusicActive(true);
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        job.onStartJob(null);
        TestLibrary.await(() -> shadowOf(job).getIsJobFinished() && getJobs().size() == 1);
        assertTrue(new SavedScreenshots(ScreenshotsJob.getFolder(mContext)).read().isEmpty());
        assertTrue(Sounds.saved(ScreenshotsJob.getFolder(mContext)).read().isEmpty());
        assertEquals("the next turn waits on", 0, getJobs().get(0).getMinLatencyMillis());
    }

    private void addReadable(int count) throws IOException {
        for (int i = 1; i <= count; i++) {
            File video = mFolder.newFile(i + ".mp4");
            Files.write(video.toPath(), new byte[]{1, 2, 3});
            add(i, video.getPath(), i);
            DataSource source = DataSource.toDataSource(video.getPath());
            ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_DURATION, "600000");
            ShadowMediaMetadataRetriever.addFrame(source, 300_000_000, Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888));
        }
    }

    @Test
    public void aTurnTakesTheScreenshotsOfTheVideos() throws Exception {
        addReadable(5);
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        assertTrue("goes on in the background", job.onStartJob(null));
        TestLibrary.await(() -> shadowOf(job).getIsJobFinished() && getJobs().size() == 1);
        assertEquals(5, new SavedScreenshots(ScreenshotsJob.getFolder(mContext)).read().size());
        assertTrue("it looks for new ones later", getJobs().get(0).getMinLatencyMillis() >= 3600_000);
    }

    private Map<String, byte[]> takeTurn() throws IOException {
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        job.onStartJob(null);
        TestLibrary.await(() -> shadowOf(job).getIsJobFinished());
        return PictureModel.saved(ScreenshotsJob.getFolder(mContext)).read();
    }

    private String key(int id) {
        return SavedScreenshots.key(new File(mFolder.getRoot(), id + ".mp4").getPath(), id);
    }

    @Test
    @Config(shadows = {ShadowSoundBands.class, ShadowPictureModel.class})
    public void aTurnLooksAtTheThumbnailsThereAre() throws Exception {
        addReadable(3);
        mLibrary.addThumbnail(1, true);
        mLibrary.addThumbnail(3, false);
        Map<String, byte[]> seen = takeTurn();
        assertEquals(TestLibrary.set(key(1), key(3)), seen.keySet());
        assertEquals(PictureModel.LENGTH, seen.get(key(1)).length);
        assertEquals("the thumbnail, not the video", (byte) 128, seen.get(key(1))[0]);
        assertEquals("the videos are read all the same", 3, new SavedScreenshots(ScreenshotsJob.getFolder(mContext)).read().size());

        // made since then
        mLibrary.addThumbnail(2, true);
        assertEquals(3, takeTurn().size());
    }

    @Test
    @Config(shadows = {ShadowSoundBands.class, ShadowPictureModel.class})
    public void aThumbnailThatWasDeletedIsForAnotherTime() throws Exception {
        addReadable(1);
        mLibrary.addThumbnail(1, true);
        File thumbnail = Thumbnails.byId(mContext).get(1L);
        byte[] picture = Files.readAllBytes(thumbnail.toPath());
        assertTrue(thumbnail.delete());
        assertTrue(takeTurn().isEmpty());
        Files.write(thumbnail.toPath(), picture);
        assertEquals(1, takeTurn().size());
    }

    @Test
    public void withoutTheModelTheVideosAreReadAllTheSame() throws Exception {
        addReadable(2);
        mLibrary.addThumbnail(1, true);
        assertTrue("it can't be opened here", takeTurn().isEmpty());
        assertEquals(2, new SavedScreenshots(ScreenshotsJob.getFolder(mContext)).read().size());
        assertEquals(2, Sounds.saved(ScreenshotsJob.getFolder(mContext)).read().size());
    }

    @Test
    @Config(shadows = {ShadowSoundBands.class, ShadowBrokenModel.class})
    public void aModelThatFailsIsNoReasonToStop() throws Exception {
        addReadable(2);
        mLibrary.addThumbnail(1, true);
        assertTrue(takeTurn().isEmpty());
        assertEquals(2, new SavedScreenshots(ScreenshotsJob.getFolder(mContext)).read().size());
    }

    @Test
    public void thenItListensToThem() throws Exception {
        addReadable(5);
        Files.write(new File(mFolder.getRoot(), "2.mp4").toPath(), new byte[0]);
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        job.onStartJob(null);
        TestLibrary.await(() -> shadowOf(job).getIsJobFinished());
        Map<String, byte[]> sounds = Sounds.saved(ScreenshotsJob.getFolder(mContext)).read();
        assertEquals(5, sounds.size());
        for (int i = 1; i <= 5; i++) {
            byte[] sound = sounds.get(SavedScreenshots.key(new File(mFolder.getRoot(), i + ".mp4").getPath(), i));
            assertEquals("video " + i, i == 2 ? 0 : Sounds.LENGTH, sound.length);
        }
    }

    @Test
    public void aServerThatOpensAVideoToListenToAnswers() throws Exception {
        addReadable(1);
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        assertNotNull(job.listenTo(new File(mFolder.getRoot(), "1.mp4").getPath()));
        job.giveUp();
        assertGoesOnSoon();
    }

    @Test
    public void aServerThatDoesNotOpenAVideoToListenToIsInTrouble() {
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        assertNull(job.listenTo(new File(mFolder.getRoot(), "not there.mp4").getPath()));
        job.giveUp();
        assertTrue(getJobs().get(0).getMinLatencyMillis() >= 3600_000);
    }

    private List<JobInfo> getJobs() {
        return mContext.getSystemService(JobScheduler.class).getAllPendingJobs();
    }

    @Test
    public void aVideoThatHangsEndsTheProcessAndTheJobGoesOnSoon() throws Exception {
        addReadable(1);
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        assertNotNull(job.take(new File(mFolder.getRoot(), "1.mp4").getPath()));
        job.giveUp();
        assertTrue(ShadowProcess.wasKilled(Process.myPid()));
        assertGoesOnSoon();
    }

    private void assertGoesOnSoon() {
        assertEquals(1, getJobs().size());
        long delay = getJobs().get(0).getMinLatencyMillis();
        assertTrue("once the process is gone: " + delay, delay > 0 && delay <= 10_000);
        assertEquals("only a deadline wakes the device up", delay, getJobs().get(0).getMaxExecutionDelayMillis());
    }

    @Test
    public void theJobGoesOnSoonIfTheServerAnsweredBeforeAVideoTookTooLong() throws Exception {
        File video = mFolder.newFile("slow.mp4"); // it gives its duration, but no picture
        ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(video.getPath()), MediaMetadataRetriever.METADATA_KEY_DURATION, "600000");
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        assertNull(job.take(video.getPath()));
        job.giveUp();
        assertGoesOnSoon();
    }

    @Test
    public void theJobGoesOnLaterIfNoneCouldBeOpenedBeforeTheOneThatHangs() throws Exception {
        File silent = mFolder.newFile("silent.mp4"); // avos takes any path, without asking the server
        File video = mFolder.newFile("damaged.mp4");
        ShadowMediaMetadataRetriever.addException(DataSource.toDataSource(video.getPath()), new RuntimeException("setDataSource failed"));
        ScreenshotsJob job = Robolectric.setupService(ScreenshotsJob.class);
        assertNull(job.take(silent.getPath()));
        assertNull(job.take(video.getPath()));
        job.giveUp();
        assertTrue(ShadowProcess.wasKilled(Process.myPid()));
        assertTrue("the server is in trouble", getJobs().get(0).getMinLatencyMillis() >= 3600_000);
        assertEquals("a deadline would not wait for the charger", 0, getJobs().get(0).getMaxExecutionDelayMillis());
    }

    @Test
    public void whatIsMissingIsTheFirstFolderThatIsNotThere() throws IOException {
        ScreenshotsJob job = new ScreenshotsJob();
        String root = mFolder.getRoot().getPath() + "/";
        mFolder.newFolder("films");
        mFolder.newFile("films/a.mp4");
        mFolder.newFile("films/50% #1.mp4"); // a path, not a URL
        assertNull(job.findMissing(root + "films/a.mp4"));
        assertNull(job.findMissing(root + "films/50% #1.mp4"));
        assertEquals("only the video", root + "films/b.mp4", job.findMissing(root + "films/b.mp4"));
        assertEquals("renamed, or a drive that was unplugged", root + "series/", job.findMissing(root + "series/one/c.mp4"));
    }

    @Test
    public void aServerThatDoesNotAnswerIsMissingWithItsShares() {
        // nothing is at that port
        assertEquals("smb://127.0.0.1:1/videos/", new ScreenshotsJob().findMissing("smb://127.0.0.1:1/videos/one/a%20b.mp4"));
    }
}
