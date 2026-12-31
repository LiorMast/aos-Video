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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SavedLinksTest {

    private static final String[] WORDS = {"beach", "mountain", "city", "beach city", "mountain lake", "lake"};

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();
    private RecordFile mFile;
    private final List<Long> mIds = new ArrayList<>();
    private final List<VideoLikeness.Features> mVideos = new ArrayList<>();
    private final AtomicInteger mFound = new AtomicInteger();

    @Before
    public void setUp() {
        mFile = new RecordFile(new File(mFolder.getRoot(), "links"));
        for (int i = 0; i < 300; i++) add(1000 + i, WORDS[i % 6]);
    }

    private void add(long id, String words) {
        mIds.add(id);
        mVideos.add(new VideoLikeness.Features("/v/" + words + " " + id + ".mp4", 0, 0, 0, id * 1000, null, null, null, null));
    }

    private List<Neighbours> find() {
        mFound.set(0);
        return SavedLinks.find(mIds, mVideos, 5, () -> new VideoLikeness(mVideos), mFile, (done, total) -> mFound.set(total));
    }

    @Test
    public void theLinksAreTheClosestVideos() {
        List<Neighbours> links = find();
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(300, mFound.get());
        assertEquals(300, links.size());
        for (int i = 0; i < 300; i += 37) {
            assertArrayEquals(likeness.closest(i, 5).videos, links.get(i).videos);
            assertArrayEquals(likeness.closest(i, 5).likeness, links.get(i).likeness, 0);
        }
    }

    @Test
    public void theyAreFoundOnce() {
        List<Neighbours> links = find();
        // the order of the videos may be another one
        mIds.add(0, mIds.remove(299));
        mVideos.add(0, mVideos.remove(299));
        List<Neighbours> again = SavedLinks.find(mIds, mVideos, 5, () -> {
            throw new AssertionError("nothing to compare");
        }, mFile, (done, total) -> { });
        assertEquals(links.get(299).videos[0] + 1, again.get(0).videos[0]);
        assertArrayEquals(links.get(299).likeness, again.get(0).likeness, 0);
    }

    @Test
    public void aNewVideoAndAChangedOneGetTheirOwnLinksOnly() {
        find();
        add(5000, "beach city");
        mVideos.set(7, new VideoLikeness.Features("/v/lake 1007.mp4", 0, 0, 0, 12345, null, null, null, null));
        List<Neighbours> links = find();
        assertEquals(2, mFound.get());
        assertEquals(5, links.get(300).videos.length);
        find();
        assertEquals("saved too", 0, mFound.get());
    }

    @Test
    public void aVideoWithNewScreenshotsGetsItsOwnLinks() {
        find();
        VideoLikeness.Features before = mVideos.get(7);
        mVideos.set(7, new VideoLikeness.Features(before.path, 0, 0, 0, before.modified, null, new byte[Screenshots.LENGTH], null, null));
        find();
        assertEquals(1, mFound.get());
    }

    @Test
    public void aVideoThatWasListenedToGetsItsOwnLinks() {
        find();
        VideoLikeness.Features before = mVideos.get(7);
        mVideos.set(7, new VideoLikeness.Features(before.path, 0, 0, 0, before.modified, null, null, new byte[Sounds.LENGTH], null));
        find();
        assertEquals(1, mFound.get());
    }

    @Test
    public void aVideoWhoseThumbnailWasLookedAtGetsItsOwnLinks() {
        find();
        VideoLikeness.Features before = mVideos.get(7);
        mVideos.set(7, new VideoLikeness.Features(before.path, 0, 0, 0, before.modified, null, null, null, new byte[PictureModel.LENGTH]));
        find();
        assertEquals(1, mFound.get());
    }

    @Test
    public void linksThatAnotherWayToCompareFoundAreFoundAgain() throws IOException {
        find();
        Map<String, byte[]> before = mFile.read();
        before.keySet().removeIf(key -> key.endsWith(" " + VideoLikeness.VERSION));
        assertEquals("the videos and nothing else", 300, before.size());
        before.put("alone " + (VideoLikeness.VERSION - 1), new byte[4]);
        mFile.write(before);
        find();
        assertEquals(300, mFound.get());
        find();
        assertEquals(0, mFound.get());
    }

    @Test
    public void aVideoThatIsGoneIsNoNeighbourAnyMore() {
        int closest = find().get(0).videos[0];
        long gone = mIds.remove(closest);
        mVideos.remove(closest);
        List<Neighbours> links = find();
        assertEquals("nothing found again", 0, mFound.get());
        assertEquals(4, links.get(0).videos.length);
        for (int video : links.get(0).videos) assertTrue(mIds.get(video) != gone);
        assertFalse(links.get(0).contains(0));
    }

    @Test
    public void allAreFoundAgainOnceOneInAHundredChanged() {
        find();
        add(5000, "beach");
        find();
        assertEquals(1, mFound.get());
        add(5001, "beach");
        find();
        assertEquals(1, mFound.get());
        add(5002, "beach");
        find();
        assertEquals(1, mFound.get());
        add(5003, "beach"); // the fourth one, for 304 videos
        find();
        assertEquals(304, mFound.get());
        add(5004, "beach");
        find();
        assertEquals("counted from there again", 1, mFound.get());
    }
}
