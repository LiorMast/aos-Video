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

import com.archos.mediacenter.video.utils.CategoryNameMatcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * How alike the videos of the library are, whatever their categories, from 0 to 1: by the words of their
 * file names, the pattern of the file (shape of its name, extension, resolution, size), when they were
 * saved, what their screenshots and thumbnails look like, what the thumbnails show and what they sound like.
 * The weights were measured, see doc/CATEGORY_SUGGESTIONS.md.
 * Never changes once made: several threads can use it.
 */
final class VideoLikeness {

    /** One more each time anything here is changed that makes videos more or less alike. */
    static final int VERSION = 3;

    static final float WORDS = 0.288f;
    static final float PATTERN = 0.0648f;
    static final float TIME = 0.0792f;
    // the pictures: the first ones and the last ones, where the intros and outros are, and the ones between
    static final float BEGINNING = 0.09f;
    static final float MIDDLE = 0.108f;
    static final float END = 0.09f;
    static final float SOUND = 0.08f;
    static final float SEEN = 0.2f;

    // two videos that are less alike are not neighbours
    private static final float MIN_LIKENESS = 0.02f;
    // pictures that are less alike than this have nothing in common
    private static final float UNLIKE_PICTURES = 0.2f;
    // saved that long after the other, a video is half as alike
    private static final float HALF_TIME_SECONDS = 3600;
    private static final int SHAPE_LENGTH = 14;
    // from that angle on, two sounds or what two pictures show have nothing in common (ValueTable)
    private static final double UNLIKE_SOUND = 0.4 * Math.PI;
    private static final double UNLIKE_SEEN = 0.5 * Math.PI;

    // the pictures of a video: the screenshots in the order of ScreenshotTimes, then the thumbnail. They are in
    // parts of EACH, whose pictures are alike: the beginning, the middle, the end, and the thumbnail alone
    private static final int EACH = ScreenshotTimes.EACH;
    private static final int THUMBNAIL = ScreenshotTimes.COUNT;
    private static final int PICTURES = THUMBNAIL + 1;
    private static final int PARTS = THUMBNAIL / EACH + 1;
    // a look that more than 1 in 50 videos have, and more than 50, tells nothing: often the logo of the site they come
    // from. Looked for among that many videos of the library
    private static final int SAMPLE = 500;
    private static final int COMMON_SHARE = 50;
    private static final int COMMON_VIDEOS = 50;
    // two pictures have the same look if at most that many of their values are on different sides of the usual one
    private static final int SAME_LOOK = PictureEdges.LENGTH / 5;
    // of a picture in mPictures
    private static final int LONGS = 2;
    // by how many values of two pictures are on different sides of the usual one: how alike they are
    private static final float[] ALIKE = new float[PictureEdges.LENGTH + 1];
    static {
        for (int different = 0; different < ALIKE.length; different++) {
            double cosine = Math.cos(Math.PI * different / PictureEdges.LENGTH); // of the angle between them, about
            ALIKE[different] = (float) Math.max(0, (cosine - UNLIKE_PICTURES) / (1 - UNLIKE_PICTURES));
        }
    }

    /** What is known of a video. */
    static final class Features {
        final String path;
        final int width;
        final int height;
        final long size;
        final long modified;
        final byte[] picture;
        final byte[] screenshots;
        final byte[] sound;
        final byte[] seen;

        /**
         * @param path as the media library writes it (the _data column)
         * @param modified when the file was saved, in seconds, 0 if unknown
         * @param picture the edges of its thumbnail (PictureEdges), or null without one
         * @param screenshots the edges of its screenshots (Screenshots), or null without any
         * @param sound what it sounds like (Sounds), or null if that is unknown
         * @param seen what its thumbnail shows (PictureModel), or null if that is unknown
         */
        Features(String path, int width, int height, long size, long modified, byte[] picture, byte[] screenshots,
                 byte[] sound, byte[] seen) {
            this.path = path;
            this.width = width;
            this.height = height;
            this.size = size;
            this.modified = modified;
            this.picture = picture;
            this.screenshots = screenshots;
            this.sound = sound;
            this.seen = seen;
        }

        /** @return whether there is something to see on that picture */
        private boolean shows(int picture) {
            return getValues(picture) != null && !PictureEdges.isBlank(getValues(picture), getStart(picture));
        }

        /** @return where the values of that picture are, from getStart() on */
        private byte[] getValues(int picture) {
            return picture == THUMBNAIL ? this.picture : screenshots;
        }

        private static int getStart(int picture) {
            return picture == THUMBNAIL ? 0 : picture * PictureEdges.LENGTH;
        }
    }

    private final FeatureTable<String> mWords;
    private final FeatureTable<String> mPatterns;
    private final long[] mModified;
    // a bit for each value of each picture of each video: whether it is more than usual. The values themselves
    // tell hardly more, and take ten times as long to compare
    private final long[] mPictures;
    // a bit for each picture of each video that is there and tells something
    private final int[] mShown;
    private final ValueTable mSounds;
    private final ValueTable mSeen;

    VideoLikeness(List<Features> videos) {
        List<Set<String>> words = new ArrayList<>(Collections.nCopies(videos.size(), null));
        List<List<String>> patterns = new ArrayList<>(Collections.nCopies(videos.size(), null));
        mModified = new long[videos.size()];
        Parallel.forEach(mModified.length, i -> {
            Features video = videos.get(i);
            words.set(i, RecommendationIndex.words(video.path));
            patterns.set(i, pattern(video));
            mModified[i] = video.modified;
        });
        mWords = RecommendationIndex.wordTable(words);
        mPatterns = new FeatureTable<>(patterns, Integer.MAX_VALUE);
        mPictures = new long[mModified.length * PICTURES * LONGS];
        mShown = new int[mModified.length];
        compare(videos);
        dropCommonLooks();
        List<byte[]> sounds = new ArrayList<>();
        List<byte[]> seen = new ArrayList<>();
        for (Features video : videos) {
            sounds.add(video.sound);
            seen.add(video.seen);
        }
        mSounds = new ValueTable(sounds, Sounds.LENGTH, UNLIKE_SOUND);
        mSeen = new ValueTable(seen, PictureModel.LENGTH, UNLIKE_SEEN);
    }

    int size() {
        return mModified.length;
    }

    /** @return the shape of the file name ("IMG_2026" is "a_94"), its extension, the resolution and the size */
    private static List<String> pattern(Features video) {
        String name = CategoryNameMatcher.displayFileName(video.path);
        int extension = name.lastIndexOf('.');
        String shape = shape(extension > 0 ? name.substring(0, extension) : name);
        // a power of 2, so that about the same size is the same
        int magnitude = 64 - Long.numberOfLeadingZeros(video.size);
        return Arrays.asList("name " + shape.substring(0, Math.min(SHAPE_LENGTH, shape.length())),
                "extension " + (extension > 0 ? name.substring(extension).toLowerCase(Locale.ROOT) : ""),
                "resolution " + video.width + "x" + video.height, "size " + magnitude);
    }

    // no regular expression, see RecommendationIndex.words
    private static String shape(String name) {
        StringBuilder shape = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); ) {
            int start = i;
            if (Character.isLetter(name.codePointAt(i))) {
                while (i < name.length() && Character.isLetter(name.codePointAt(i))) i += Character.charCount(name.codePointAt(i));
                shape.append('a');
            } else if (RecommendationIndex.isNumber(name.codePointAt(i))) {
                while (i < name.length() && RecommendationIndex.isNumber(name.codePointAt(i))) i += Character.charCount(name.codePointAt(i));
                shape.append('9').append(i - start);
            } else {
                shape.append(name.charAt(i++));
            }
        }
        return shape.toString();
    }

    /** Makes the pictures comparable: a value that is about the same in all the ones of a part tells nothing. */
    private void compare(List<Features> videos) {
        long[][] sums = new long[PARTS][PictureEdges.LENGTH];
        int[] counts = new int[PARTS];
        for (int video = 0; video < mShown.length; video++) {
            for (int picture = 0; picture < PICTURES; picture++) {
                if (!videos.get(video).shows(picture)) continue;
                mShown[video] |= 1 << picture;
                counts[picture / EACH]++;
                byte[] values = videos.get(video).getValues(picture);
                int start = Features.getStart(picture);
                long[] sum = sums[picture / EACH];
                for (int i = 0; i < PictureEdges.LENGTH; i++) sum[i] += values[start + i] & 0xff;
            }
        }
        Parallel.forEach(mShown.length, video -> {
            for (int picture = 0; picture < PICTURES; picture++) {
                if ((mShown[video] & 1 << picture) == 0) continue;
                byte[] values = videos.get(video).getValues(picture);
                int start = Features.getStart(picture);
                long[] sum = sums[picture / EACH];
                long count = counts[picture / EACH];
                int to = (video * PICTURES + picture) * LONGS;
                for (int i = 0; i < PictureEdges.LENGTH; i++)
                    if ((values[start + i] & 0xff) * count > sum[i]) mPictures[to + i / 64] |= 1L << (i % 64);
            }
        });
    }

    private void dropCommonLooks() {
        int[] shown = mShown.clone();
        Parallel.forEach(shown.length, video -> {
            for (int picture = 0; picture < PICTURES; picture++)
                if ((shown[video] >> picture & 1) != 0 && isCommon(video, picture, shown)) mShown[video] &= ~(1 << picture);
        });
    }

    /** @return whether many videos have that look somewhere in the same part */
    private boolean isCommon(int video, int picture, int[] shown) {
        long[] pictures = mPictures;
        int from = picture / EACH * EACH;
        int to = Math.min(from + EACH, PICTURES);
        long first = pictures[(video * PICTURES + picture) * LONGS];
        long second = pictures[(video * PICTURES + picture) * LONGS + 1];
        int sample = Math.min(SAMPLE, shown.length);
        int most = sample * Math.max(shown.length / COMMON_SHARE, COMMON_VIDEOS) / shown.length;
        int have = 0;
        for (int i = 0; i < sample; i++) {
            int other = (int) ((long) i * shown.length / sample);
            int theirs = shown[other];
            for (int its = from, b = (other * PICTURES + from) * LONGS; its < to; its++, b += LONGS) {
                if ((theirs >> its & 1) == 0) continue;
                int different = Long.bitCount(first ^ pictures[b]);
                if (different > SAME_LOOK) continue; // as good as always: the other half is rarely needed
                if (different + Long.bitCount(second ^ pictures[b + 1]) > SAME_LOOK) continue;
                if (++have > most) return true;
                break;
            }
        }
        return false;
    }

    float between(int video, int other) {
        return WORDS * mWords.get(video).similarity(mWords.get(other))
                + PATTERN * mPatterns.get(video).similarity(mPatterns.get(other))
                + SOUND * mSounds.similarity(video, other) + SEEN * mSeen.similarity(video, other) + byTimeAndPictures(video, other);
    }

    /** @return how alike every video is to that one, itself 0 */
    float[] toEvery(int video) {
        float[] likeness = new float[mModified.length];
        mWords.addSimilarities(mWords.get(video), WORDS, likeness);
        mPatterns.addSimilarities(mPatterns.get(video), PATTERN, likeness);
        mSounds.addSimilarities(video, SOUND, likeness);
        mSeen.addSimilarities(video, SEEN, likeness);
        for (int other = 0; other < likeness.length; other++) likeness[other] += byTimeAndPictures(video, other);
        likeness[video] = 0;
        return likeness;
    }

    private float byTimeAndPictures(int video, int other) {
        float likeness = 0;
        if (mModified[video] > 0 && mModified[other] > 0)
            likeness = TIME / (1 + Math.abs(mModified[video] - mModified[other]) / HALF_TIME_SECONDS);
        if (mShown[video] == 0 || mShown[other] == 0) return likeness;
        return likeness + BEGINNING * best(video, other, 0) + MIDDLE * middle(video, other) + END * best(video, other, 2);
    }

    // most of the work of comparing a library is in these two: no other method is called, which a debug build
    // would take long to do

    /** @return how alike the two most alike screenshots of that part are: intros don't all start at the same moment */
    private float best(int video, int other, int part) {
        long[] pictures = mPictures;
        int from = part * EACH;
        int mine = mShown[video] >> from;
        int its = mShown[other] >> from;
        int a = (video * PICTURES + from) * LONGS;
        int least = PictureEdges.LENGTH;
        for (int i = 0; i < EACH; i++, a += LONGS) {
            if ((mine >> i & 1) == 0) continue;
            long first = pictures[a];
            long second = pictures[a + 1];
            int b = (other * PICTURES + from) * LONGS;
            for (int j = 0; j < EACH; j++, b += LONGS) {
                if ((its >> j & 1) == 0) continue;
                int different = Long.bitCount(first ^ pictures[b]) + Long.bitCount(second ^ pictures[b + 1]);
                if (different < least) least = different;
            }
        }
        return ALIKE[least];
    }

    /** @return how alike the pictures of the same moments between are, the thumbnail being one of them */
    private float middle(int video, int other) {
        long[] pictures = mPictures;
        int both = mShown[video] & mShown[other];
        float sum = 0;
        int count = 0;
        for (int picture = EACH; picture < PICTURES; picture++) {
            if (picture == 2 * EACH) picture = THUMBNAIL;
            if ((both >> picture & 1) == 0) continue;
            int a = (video * PICTURES + picture) * LONGS;
            int b = (other * PICTURES + picture) * LONGS;
            sum += ALIKE[Long.bitCount(pictures[a] ^ pictures[b]) + Long.bitCount(pictures[a + 1] ^ pictures[b + 1])];
            count++;
        }
        return count == 0 ? 0 : sum / count;
    }

    /** @return the videos most like that one, at most count, the closest first */
    Neighbours closest(int video, int count) {
        float[] all = toEvery(video);
        int[] videos = new int[count];
        float[] likeness = new float[count];
        int found = 0;
        for (int other = 0; other < all.length; other++) {
            if (all[other] <= (found < count ? MIN_LIKENESS : likeness[count - 1])) continue;
            int place = found < count ? found++ : count - 1;
            for (; place > 0 && likeness[place - 1] < all[other]; place--) {
                videos[place] = videos[place - 1];
                likeness[place] = likeness[place - 1];
            }
            videos[place] = other;
            likeness[place] = all[other];
        }
        return new Neighbours(Arrays.copyOf(videos, found), Arrays.copyOf(likeness, found));
    }
}
