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

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SavedScreenshotsTest {

    private static final byte[] VALUES = {1, 2, 3};

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();
    private final Map<String, Long> mVideos = new LinkedHashMap<>();
    private final TestSource mSource = new TestSource();

    /** Videos that give their values, unless the test says otherwise. */
    private static final class TestSource implements SavedScreenshots.Source {
        final List<String> taken = Collections.synchronizedList(new ArrayList<>());
        // how many are taken at this moment, and at most
        final AtomicInteger now = new AtomicInteger();
        final AtomicInteger most = new AtomicInteger();
        CountDownLatch together = new CountDownLatch(0);
        final Set<String> damaged = new HashSet<>();
        final Set<String> gone = new HashSet<>();
        final Set<String> deadly = new HashSet<>();
        // shares and folders, ending with a /
        final Set<String> goneFolders = new HashSet<>();
        // the one that disappears while a video in it is read
        String goneOnceTaken;
        final List<String> lookedFor = Collections.synchronizedList(new ArrayList<>());

        @Override
        public byte[] take(String path) {
            taken.add(path);
            if (goneOnceTaken != null && path.startsWith(goneOnceTaken)) goneFolders.add(goneOnceTaken);
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            together.countDown();
            try {
                together.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            now.decrementAndGet();
            if (deadly.contains(path)) throw new AssertionError("the process ends");
            return damaged.contains(path) || findMissing(path) != null ? null : VALUES;
        }

        @Override
        public String findMissing(String path) {
            lookedFor.add(path);
            for (String folder : goneFolders) if (path.startsWith(folder)) return folder;
            return gone.contains(path) ? path : null;
        }
    }

    @Before
    public void setUp() {
        for (String name : new String[]{"a", "b", "c", "d"}) mVideos.put(name, 100L);
    }

    private File folder() {
        return new File(mFolder.getRoot(), "not there yet");
    }

    // each time as if the app had started again
    private void take(int atMost) throws IOException {
        take(atMost, 1);
    }

    private void take(int atMost, int atOnce) throws IOException {
        mSource.taken.clear();
        mSource.lookedFor.clear();
        new SavedScreenshots(folder()).take(mVideos, mSource, () -> mSource.taken.size() < atMost, atOnce);
    }

    private Set<String> saved() throws IOException {
        Set<String> paths = new HashSet<>();
        Map<String, byte[]> saved = new SavedScreenshots(folder()).read();
        for (String path : mVideos.keySet()) {
            byte[] values = saved.get(SavedScreenshots.key(path, mVideos.get(path)));
            if (values != null && values.length > 0) paths.add(path);
        }
        return paths;
    }

    @Test
    public void eachVideoGetsTheirsOnceInTheGivenOrder() throws IOException {
        take(100);
        assertEquals(Arrays.asList("a", "b", "c", "d"), mSource.taken);
        assertEquals(mVideos.keySet(), saved());
        take(100);
        assertEquals(Collections.emptyList(), mSource.taken);
        mVideos.put("e", 100L);
        mVideos.put("b", 200L); // another file by now
        take(100);
        assertEquals(Arrays.asList("b", "e"), mSource.taken);
    }

    @Test
    public void itGoesOnWhereItStopped() throws IOException {
        take(3);
        assertEquals(set("a", "b", "c"), saved());
        take(3);
        assertEquals(Collections.singletonList("d"), mSource.taken);
    }

    @Test
    public void aDamagedVideoIsTriedTwice() throws IOException {
        mSource.damaged.add("b");
        take(100);
        assertEquals(set("a", "c", "d"), saved());
        take(100);
        assertEquals(Collections.singletonList("b"), mSource.taken);
        take(100);
        assertEquals(Collections.emptyList(), mSource.taken);
    }

    @Test
    public void aVideoThatFailedOnceGetsTheirsTheNextTime() throws IOException {
        mSource.damaged.add("b");
        take(100);
        mSource.damaged.clear();
        take(100);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void aVideoThatFailedComesAfterAllOthers() throws IOException {
        mSource.damaged.add("b");
        take(3);
        take(100);
        assertEquals(Arrays.asList("d", "b"), mSource.taken);
    }

    @Test
    public void theRestIsForLaterOnceSeveralFailInARow() throws IOException {
        for (int i = 0; i < 30; i++) mVideos.put("more " + i, 100L);
        for (int i = 2; i < 30; i++) mSource.damaged.add("more " + i);
        take(100);
        assertEquals("six are fine, five are not", 11, mSource.taken.size());
        // the server delivers again
        mSource.damaged.clear();
        take(100);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void damagedVideosHereAndThereStopNothing() throws IOException {
        for (int i = 0; i < 30; i++) {
            mVideos.put("more " + i, 100L);
            if (i % 2 == 0) mSource.damaged.add("more " + i);
        }
        take(100);
        assertEquals(34, mSource.taken.size());
    }

    @Test
    public void aVideoThatIsNotThereIsLookedForAgain() throws IOException {
        mSource.gone.add("b");
        for (int i = 0; i < 3; i++) take(100);
        assertEquals("not read in vain", Collections.emptyList(), mSource.taken);
        assertEquals(set("a", "c", "d"), saved());
        mSource.gone.clear();
        take(100);
        assertEquals(Collections.singletonList("b"), mSource.taken);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void nothingIsDecidedWhileTheShareOrFolderIsGone() throws IOException {
        mVideos.clear();
        for (String name : new String[]{"nas/a", "nas/b", "disk/c", "nas/d", "disk/e"}) mVideos.put(name, 100L);
        mSource.goneFolders.add("nas/");
        for (int i = 0; i < 3; i++) {
            take(100);
            assertEquals(i == 0 ? Arrays.asList("disk/c", "disk/e") : Collections.emptyList(), mSource.taken);
        }
        assertEquals("the others in it are not even looked for", Collections.singletonList("nas/a"), mSource.lookedFor);
        assertEquals(set("disk/c", "disk/e"), saved());
        mSource.goneFolders.clear();
        take(100);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void aVideoIsNotToBlameIfItsShareIsGoneMeanwhile() throws IOException {
        mVideos.put("nas/x", 100L);
        for (int i = 0; i < 3; i++) {
            mSource.goneOnceTaken = "nas/";
            take(100);
            mSource.goneOnceTaken = null;
            mSource.goneFolders.clear();
        }
        take(100);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void aVideoThatHangsBecauseItsServerFailsIsNotToBlame() throws IOException {
        mVideos.put("nas/x", 100L);
        mVideos.put("nas/y", 100L);
        for (int i = 0; i < 3; i++) {
            mSource.deadly.add("nas/x");
            assertThrows(AssertionError.class, () -> take(100));
            mSource.deadly.clear();
            mSource.goneFolders.add("nas/");
            take(100);
            assertEquals("known without trying the next one", Collections.emptyList(), mSource.taken);
            mSource.goneFolders.clear();
        }
        take(100);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void aVideoThatEndsTheProcessTwiceIsLeftAlone() throws IOException {
        mSource.deadly.add("b");
        assertThrows(AssertionError.class, () -> take(100));
        assertThrows(AssertionError.class, () -> take(100));
        assertEquals("after the others", Arrays.asList("c", "d", "b"), mSource.taken);
        take(100);
        assertEquals(Collections.emptyList(), mSource.taken);
        assertEquals(set("a", "c", "d"), saved());
    }

    @Test
    public void aVideoCutOffOnceGetsTheirsTheNextTime() throws IOException {
        mSource.deadly.add("b");
        assertThrows(AssertionError.class, () -> take(100));
        mSource.deadly.clear();
        take(100);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void severalAreTakenAtOnce() throws IOException {
        for (int i = 0; i < 20; i++) mVideos.put("more " + i, 100L);
        mSource.together = new CountDownLatch(3); // the first ones wait for each other
        take(100, 3);
        assertEquals(3, mSource.most.get());
        assertEquals(24, mSource.taken.size());
        assertEquals(mVideos.keySet(), saved());
        assertFalse(new File(folder(), "screenshots.reading").exists());
    }

    @Test
    public void theOnesNextToAVideoThatEndsTheProcessGetTheirs() throws IOException {
        mSource.deadly.add("b");
        // all three were being read, whichever was the reason
        mSource.together = new CountDownLatch(3);
        assertThrows(AssertionError.class, () -> take(3, 3));
        // now one by one, after the one that is left
        mSource.most.set(0);
        assertThrows(AssertionError.class, () -> take(100, 3));
        assertEquals(1, mSource.most.get());
        take(100, 3);
        assertEquals(set("a", "c", "d"), saved());
        assertFalse(mSource.taken.contains("b"));
    }

    @Test
    public void whatWasSavedStaysWhenTheProcessEndsRightAfter() throws IOException {
        take(100);
        // the note of the video being read was not removed any more
        try (DataOutputStream note = new DataOutputStream(new FileOutputStream(new File(folder(), "screenshots.reading")))) {
            note.writeInt(2);
            note.writeUTF(SavedScreenshots.key("b", 100));
            note.writeUTF(SavedScreenshots.key("c", 100));
        }
        take(100);
        assertEquals(Collections.emptyList(), mSource.taken);
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void whatElseIsReadOfTheVideosHasAFileOfItsOwn() throws IOException {
        take(100);
        SavedScreenshots others = new SavedScreenshots(folder(), "others", VALUES.length);
        assertEquals(Collections.emptySet(), others.read().keySet());
        others.take(first(mVideos, 2), mSource, () -> true, 1);
        assertEquals(2, new SavedScreenshots(folder(), "others", VALUES.length).read().size());
        assertEquals(mVideos.keySet(), saved());
    }

    @Test
    public void aStepIsAboutAThousandVideosWhateverIsKeptOfEach() throws IOException {
        Map<String, Long> videos = new LinkedHashMap<>();
        String folder = "smb://192.168.1.20/videos/a folder with a name/another one with a name/";
        for (int i = 0; i < 3000; i++) videos.put(folder + "video number " + i + ".mp4", 123456789L);
        for (int length : new int[]{Sounds.LENGTH, Screenshots.LENGTH}) {
            Map<String, byte[]> records = new LinkedHashMap<>();
            for (String path : videos.keySet()) records.put(SavedScreenshots.key(path, videos.get(path)), new byte[length]);
            File file = new File(folder(), "of " + length);
            new RecordFile(file).write(records);
            long steps = new SavedScreenshots(folder(), "of " + length, length).getSteps();
            assertTrue(length + " bytes: " + steps, steps >= 2 && steps <= 4);
        }
    }

    @Test
    public void theOnesThatWereNotThereAreKnown() throws IOException {
        mSource.gone.add("b");
        mSource.goneFolders.add("smb://nas/films/");
        mVideos.put("smb://nas/films/one/e", 100L);
        SavedScreenshots screenshots = new SavedScreenshots(folder());
        screenshots.take(mVideos, mSource, () -> true, 1);
        assertTrue(screenshots.isMissing("b"));
        assertTrue(screenshots.isMissing("smb://nas/films/two/f"));
        assertFalse(screenshots.isMissing("a"));
    }

    @Test
    public void untilNearlyAllAreThereTheyCountAThousandAtATime() {
        Map<String, byte[]> saved = new LinkedHashMap<>();
        for (int i = 0; i < 2345; i++) saved.put("video " + i, VALUES);
        assertEquals(2000, SavedScreenshots.settled(saved, 5000).size());
        assertTrue(SavedScreenshots.settled(saved, 5000).containsKey("video 1999"));
        assertEquals("nearly all of them", 2345, SavedScreenshots.settled(saved, 2400).size());
        assertEquals(0, SavedScreenshots.settled(new LinkedHashMap<>(), 2400).size());
        // a small library doesn't wait for a thousand
        assertEquals(200, SavedScreenshots.settled(first(saved, 234), 1000).size());
        assertArrayEquals(VALUES, SavedScreenshots.settled(saved, 5000).get("video 0"));
    }

    private static Set<String> set(String... paths) {
        return new HashSet<>(Arrays.asList(paths));
    }

    private static <T> Map<String, T> first(Map<String, T> all, int count) {
        Map<String, T> first = new LinkedHashMap<>();
        for (String key : all.keySet()) if (first.size() < count) first.put(key, all.get(key));
        return first;
    }
}
