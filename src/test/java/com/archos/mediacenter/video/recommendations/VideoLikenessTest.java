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

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VideoLikenessTest {

    private static final long HOUR = 3600;

    private final List<VideoLikeness.Features> mVideos = new ArrayList<>();

    // each clue gets values of its own unless the test gives them, so that no other makes videos alike
    private void add(String name, int width, long size, long modified, byte[] picture) {
        mVideos.add(new VideoLikeness.Features("/videos/" + name, width, width, size, modified, picture));
    }

    private void addNamed(String name) {
        int i = mVideos.size() + 1;
        add(name + "." + "x".repeat(i), i, 1L << (2 * i), i * 100000 * HOUR, null);
    }

    private static byte[] picture(int strongFrom, int strongTo) {
        byte[] picture = new byte[PictureEdges.LENGTH];
        for (int i = 0; i < picture.length; i++) picture[i] = (byte) (i >= strongFrom && i < strongTo ? 200 : 10);
        return picture;
    }

    @Test
    public void videosWithTheSameWordsAreAlike() {
        addNamed("beach holiday 1");
        addNamed("beach holiday 22b");
        addNamed("mountain bike 333cc4");
        addNamed("mountain hike 4d5e6f7");
        // a word counts once two videos have it
        addNamed("bike 1a");
        addNamed("hike 1b2");
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals("all the weight of the words", VideoLikeness.WORDS, likeness.between(0, 1), 0.02);
        assertEquals(0, likeness.between(0, 2), 0.001);
        assertTrue("one word of two", likeness.between(2, 3) > 0.1 && likeness.between(2, 3) < VideoLikeness.WORDS);
    }

    @Test
    public void namesOfTheSameShapeAreAlike() {
        // the shape of the name, the extension, the resolution and the size: all four the same
        add("IMG_20260102_1234.mp4", 1080, 1000, 100000 * HOUR, null);
        add("VID_20250304_9876.mp4", 1080, 1001, 200000 * HOUR, null);
        add("something else.mkv", 720, 5000000, 300000 * HOUR, null);
        add("another one here.avi", 480, 90000000000L, 400000 * HOUR, null);
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(VideoLikeness.PATTERN, likeness.between(0, 1), 0.001);
        assertEquals(0, likeness.between(0, 2), 0.001);
    }

    @Test
    public void filesSavedAtTheSameTimeAreAlike() {
        add("a.b", 1, 1, 50000 * HOUR, null);
        add("c1.dd", 2, 100, 50000 * HOUR, null);
        add("ee22.fff", 3, 10000, 50001 * HOUR, null);
        add("g333g.hhhh", 4, 1000000, 90000 * HOUR, null);
        add("4444.i", 5, 100000000, 0, null);
        add("j55555.kk", 6, 10000000000L, 0, null);
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(VideoLikeness.TIME, likeness.between(0, 1), 0.001);
        assertEquals("an hour apart", VideoLikeness.TIME / 2, likeness.between(0, 2), 0.001);
        assertEquals(0, likeness.between(0, 3), 0.001);
        assertEquals("unknown dates are not the same date", 0, likeness.between(4, 5), 0.001);
    }

    @Test
    public void videosThatLookTheSameAreAlike() {
        byte[][] pictures = {picture(0, 20), picture(0, 20), picture(50, 70), picture(50, 70), null, null};
        for (int i = 0; i < pictures.length; i++)
            add("1".repeat(i + 1) + "." + "x".repeat(i + 1), i + 1, 1L << (3 * i), (i + 1) * 100000 * HOUR, pictures[i]);
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(VideoLikeness.PICTURE, likeness.between(0, 1), 0.01);
        assertEquals(0, likeness.between(0, 2), 0.001);
        assertEquals("no picture tells nothing", 0, likeness.between(4, 5), 0.001);
        assertEquals(0, likeness.between(0, 4), 0.001);
    }

    @Test
    public void theLikenessToEveryVideoIsTheSameAsBetweenTwo() {
        addAlbum();
        VideoLikeness likeness = new VideoLikeness(mVideos);
        float[] all = likeness.toEvery(3);
        assertEquals(mVideos.size(), all.length);
        for (int i = 0; i < all.length; i++)
            assertEquals("video " + i, i == 3 ? 0 : likeness.between(3, i), all[i], 1e-5);
    }

    @Test
    public void theClosestVideosComeFirstAndNeverTheVideoItself() {
        addAlbum();
        VideoLikeness likeness = new VideoLikeness(mVideos);
        Neighbours closest = likeness.closest(3, 4);
        float[] all = likeness.toEvery(3);
        Integer[] byLikeness = new Integer[all.length];
        Arrays.setAll(byLikeness, i -> i);
        Arrays.sort(byLikeness, (a, b) -> Float.compare(all[b], all[a]));
        assertEquals(4, closest.videos.length);
        for (int i = 0; i < 4; i++) {
            assertTrue(closest.videos[i] != 3);
            assertEquals(all[byLikeness[i]], closest.likeness[i], 1e-6);
            assertEquals(all[closest.videos[i]], closest.likeness[i], 1e-6);
        }
    }

    @Test
    public void aVideoLikeNoOtherHasNoNeighbour() {
        addNamed("beach");
        addNamed("mountain 22");
        assertArrayEquals(new int[0], new VideoLikeness(mVideos).closest(0, 15).videos);
    }

    // videos that share some of everything
    private void addAlbum() {
        String[] words = {"beach", "mountain", "city", "beach city", "mountain lake", "lake"};
        for (int i = 0; i < 24; i++)
            add(words[i % 6] + " " + i + (i % 4 == 0 ? ".mkv" : ".mp4"), 360 * (1 + i % 3), 1000L << (i % 5),
                (1000 + i * i) * HOUR / 2, i % 7 == 0 ? null : picture(i % 5 * 8, i % 5 * 8 + 20));
    }
}
