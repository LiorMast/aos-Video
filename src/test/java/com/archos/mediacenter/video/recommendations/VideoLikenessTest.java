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
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VideoLikenessTest {

    private static final long HOUR = 3600;

    private final List<VideoLikeness.Features> mVideos = new ArrayList<>();

    // each clue gets values of its own unless the test gives them, so that no other makes videos alike
    private void add(String name, int width, long size, long modified, byte[] picture) {
        add(name, width, size, modified, picture, null);
    }

    private void add(String name, int width, long size, long modified, byte[] picture, byte[] screenshots) {
        add(name, width, size, modified, picture, screenshots, null, null);
    }

    private void add(String name, int width, long size, long modified, byte[] picture, byte[] screenshots, byte[] sound,
                     byte[] seen) {
        mVideos.add(new VideoLikeness.Features("/videos/" + name, width, width, size, modified, picture, screenshots, sound, seen));
    }

    private void addSeen(byte[] picture, byte[] screenshots) {
        addSeen(picture, screenshots, null);
    }

    private void addSeen(byte[] picture, byte[] screenshots, byte[] sound) {
        addSeen(picture, screenshots, sound, null);
    }

    private void addSeen(byte[] picture, byte[] screenshots, byte[] sound, byte[] seen) {
        int i = mVideos.size() + 1;
        add("1".repeat(i) + "." + "x".repeat(i), i, 1L << (2 * i), i * 100000 * HOUR, picture, screenshots, sound, seen);
    }

    private static byte[] sound(int seed) {
        byte[] values = new byte[Sounds.LENGTH];
        new Random(seed).nextBytes(values);
        return values;
    }

    // each one shows something else
    private static byte[] showing(int seed) {
        byte[] seen = new byte[PictureModel.LENGTH];
        new Random(seed).nextBytes(seen);
        return seen;
    }

    // each one looks like no other
    private static byte[] looks(int seed) {
        byte[] picture = new byte[PictureEdges.LENGTH];
        Random random = new Random(seed);
        for (int i = 0; i < picture.length; i++) picture[i] = (byte) (random.nextBoolean() ? 200 : 20);
        return picture;
    }

    // the 9 pictures by their seeds, 0 for a black one
    private static byte[] screenshots(int... seeds) {
        byte[] all = new byte[Screenshots.LENGTH];
        for (int i = 0; i < seeds.length; i++)
            if (seeds[i] != 0) System.arraycopy(looks(seeds[i]), 0, all, i * PictureEdges.LENGTH, PictureEdges.LENGTH);
        return all;
    }

    // enough other videos to tell what is usual
    private VideoLikeness amongOthers() {
        for (int i = 0; i < 20; i++) addSeen(looks(1000 + i), screenshots(IntStream.range(100 * i + 2000, 100 * i + 2009).toArray()));
        return new VideoLikeness(mVideos);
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
        byte[][] pictures = {looks(1), looks(1), looks(2), looks(2), null, null};
        for (int i = 0; i < pictures.length; i++)
            add("1".repeat(i + 1) + "." + "x".repeat(i + 1), i + 1, 1L << (3 * i), (i + 1) * 100000 * HOUR, pictures[i]);
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(VideoLikeness.MIDDLE, likeness.between(0, 1), 0.01);
        assertEquals(0, likeness.between(0, 2), 0.001);
        assertEquals("no picture tells nothing", 0, likeness.between(4, 5), 0.001);
        assertEquals(0, likeness.between(0, 4), 0.001);
    }

    @Test
    public void theSameIntroOrOutroIsFoundAtAnotherMoment() {
        addSeen(null, screenshots(1, 2, 3, 4, 5, 6, 7, 8, 9));
        addSeen(null, screenshots(11, 1, 13, 14, 15, 16, 17, 18, 19));
        addSeen(null, screenshots(21, 22, 23, 24, 25, 26, 9, 28, 29));
        addSeen(null, screenshots(9, 32, 33, 34, 35, 36, 1, 38, 39));
        VideoLikeness likeness = amongOthers();
        assertEquals(VideoLikeness.BEGINNING, likeness.between(0, 1), 0.03);
        assertEquals(VideoLikeness.END, likeness.between(0, 2), 0.03);
        assertEquals("a beginning is not an end", 0, likeness.between(0, 3), 0.03);
    }

    @Test
    public void theMiddleIsComparedAtTheSameMoment() {
        addSeen(looks(10), screenshots(1, 2, 3, 4, 5, 6, 7, 8, 9));
        addSeen(looks(10), screenshots(11, 12, 13, 4, 5, 6, 17, 18, 19));
        addSeen(looks(20), screenshots(21, 22, 23, 6, 4, 5, 27, 28, 29));
        addSeen(looks(10), screenshots(31, 32, 33, 34, 5, 36, 37, 38, 39));
        addSeen(looks(10), null);
        VideoLikeness likeness = amongOthers();
        assertEquals("all four", VideoLikeness.MIDDLE, likeness.between(0, 1), 0.03);
        assertEquals("others", 0, likeness.between(0, 2), 0.03);
        assertEquals("the thumbnail and one more", VideoLikeness.MIDDLE / 2, likeness.between(0, 3), 0.03);
        assertEquals("a video without screenshots has its thumbnail", VideoLikeness.MIDDLE, likeness.between(0, 4), 0.03);
    }

    @Test
    public void blackPicturesTellNothing() {
        addSeen(new byte[PictureEdges.LENGTH], screenshots(0, 0, 0, 0, 0, 0, 0, 0, 0));
        addSeen(new byte[PictureEdges.LENGTH], screenshots(0, 0, 0, 0, 0, 0, 0, 0, 0));
        addSeen(null, screenshots(1, 0, 0, 0, 5, 0, 0, 0, 0));
        addSeen(null, screenshots(0, 1, 0, 0, 5, 0, 0, 0, 0));
        VideoLikeness likeness = amongOthers();
        assertEquals(0, likeness.between(0, 1), 1e-5);
        assertEquals(0, likeness.between(0, 2), 1e-5);
        assertEquals("what is there is compared", VideoLikeness.BEGINNING + VideoLikeness.MIDDLE, likeness.between(2, 3), 0.03);
    }

    @Test
    public void aLookThatManyVideosHaveTellsNothing() {
        // as when half of the library comes from the same site, which puts its logo first
        addSeen(looks(41), screenshots(50, 2, 3, 4, 5, 6, 7, 8, 9));
        addSeen(looks(42), screenshots(12, 50, 13, 14, 15, 16, 17, 18, 19));
        addSeen(looks(43), screenshots(50, 2, 23, 24, 25, 26, 27, 28, 29));
        for (int i = 0; i < 60; i++) addSeen(looks(100 + i), screenshots(50, 0, 0, 0, 0, 0, 0, 0, 0));
        VideoLikeness likeness = amongOthers();
        assertEquals("only what everyone has", 0, likeness.between(0, 1), 0.03);
        assertEquals("something of their own", VideoLikeness.BEGINNING, likeness.between(0, 2), 0.03);
    }

    @Test
    public void theIntroOfASeriesStillTellsInASmallLibrary() {
        for (int i = 0; i < 40; i++) addSeen(looks(100 + i), screenshots(50, 0, 0, 0, 0, 0, 0, 0, 51));
        VideoLikeness likeness = amongOthers();
        assertEquals(VideoLikeness.BEGINNING + VideoLikeness.END, likeness.between(0, 39), 0.03);
    }

    @Test
    public void videosThatSoundTheSameAreAlike() {
        addSeen(null, null, sound(1));
        addSeen(null, null, sound(1));
        addSeen(null, null, sound(2));
        addSeen(null, null, null);
        for (int i = 0; i < 100; i++) addSeen(null, null, sound(100 + i));
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(VideoLikeness.SOUND, likeness.between(0, 1), 0.01);
        assertEquals(0, likeness.between(0, 2), 0.01);
        assertEquals("nobody listened to it yet", 0, likeness.between(0, 3), 0.001);
    }

    @Test
    public void videosWhoseThumbnailsShowTheSameAreAlike() {
        for (int seed : new int[]{1, 1, 2}) addShowing(seed);
        addSeen(null, null, null);
        for (int seed = 100; seed < 200; seed++) addShowing(seed);
        VideoLikeness likeness = new VideoLikeness(mVideos);
        assertEquals(VideoLikeness.SEEN, likeness.between(0, 1), 0.01);
        assertTrue("something else: " + likeness.between(0, 2), likeness.between(0, 2) < 0.2 * VideoLikeness.SEEN);
        assertEquals("nobody looked at it yet", 0, likeness.between(0, 3), 0.001);
        assertEquals(likeness.between(0, 1), likeness.toEvery(0)[1], 1e-5);
    }

    private void addShowing(int seed) {
        addSeen(null, null, null, showing(seed));
    }

    @Test
    public void theWeightsAreAllOfIt() {
        assertEquals(1, VideoLikeness.WORDS + VideoLikeness.PATTERN + VideoLikeness.TIME + VideoLikeness.BEGINNING
                + VideoLikeness.MIDDLE + VideoLikeness.END + VideoLikeness.SOUND + VideoLikeness.SEEN, 1e-6);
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
                (1000 + i * i) * HOUR / 2, i % 7 == 0 ? null : picture(i % 5 * 8, i % 5 * 8 + 20),
                i % 3 == 0 ? null : screenshots(i % 4, 2, 3, i, 5, 0, i % 5, 8, 9), i % 5 == 0 ? null : sound(i % 4),
                    i % 6 == 0 ? null : showing(i % 3));
    }
}
