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
 * saved and what their thumbnails look like. The weights were measured, see doc/CATEGORY_SUGGESTIONS.md.
 * Never changes once made: several threads can use it.
 */
final class VideoLikeness {

    static final float WORDS = 0.55f;
    static final float PATTERN = 0.12f;
    static final float TIME = 0.15f;
    static final float PICTURE = 0.18f;

    // two videos that are less alike are not neighbours
    private static final float MIN_LIKENESS = 0.02f;
    // pictures that are less alike than this have nothing in common
    private static final float UNLIKE_PICTURES = 0.2f;
    // saved that long after the other, a video is half as alike
    private static final float HALF_TIME_SECONDS = 3600;
    private static final int SHAPE_LENGTH = 14;
    // what a standard deviation of a picture value is in the bytes of mPictures
    private static final float PICTURE_SCALE = 20;

    /** What is known of a video. */
    static final class Features {
        final String path;
        final int width;
        final int height;
        final long size;
        final long modified;
        final byte[] picture;

        /**
         * @param path as the media library writes it (the _data column)
         * @param modified when the file was saved, in seconds, 0 if unknown
         * @param picture the edges of its thumbnail (PictureEdges), or null without one
         */
        Features(String path, int width, int height, long size, long modified, byte[] picture) {
            this.path = path;
            this.width = width;
            this.height = height;
            this.size = size;
            this.modified = modified;
            this.picture = picture;
        }
    }

    private final FeatureTable<String> mWords;
    private final FeatureTable<String> mPatterns;
    private final long[] mModified;
    // each value by how far it is from the usual one, and 1 / the length of that vector; null without a picture
    private final byte[][] mPictures;
    private final float[] mPictureScales;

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
        mPictures = new byte[mModified.length][];
        mPictureScales = new float[mModified.length];
        compare(videos);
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

    /** Makes the pictures comparable: a value that is about the same in all of them tells nothing. */
    private void compare(List<Features> videos) {
        double[] sums = new double[PictureEdges.LENGTH];
        double[] squares = new double[PictureEdges.LENGTH];
        int count = 0;
        for (Features video : videos) {
            if (video.picture == null) continue;
            count++;
            for (int i = 0; i < sums.length; i++) {
                int value = video.picture[i] & 0xff;
                sums[i] += value;
                squares[i] += value * value;
            }
        }
        int pictures = count;
        Parallel.forEach(mPictures.length, video -> {
            byte[] picture = videos.get(video).picture;
            if (picture == null) return;
            byte[] compared = new byte[PictureEdges.LENGTH];
            for (int i = 0; i < compared.length; i++) {
                double mean = sums[i] / pictures;
                double deviation = Math.sqrt(Math.max(0, squares[i] / pictures - mean * mean));
                double value = deviation == 0 ? 0 : ((picture[i] & 0xff) - mean) / deviation;
                compared[i] = (byte) Math.max(-127, Math.min(127, Math.round(value * PICTURE_SCALE)));
            }
            int square = product(compared, compared);
            if (square == 0) return;
            mPictures[video] = compared;
            mPictureScales[video] = (float) (1 / Math.sqrt(square));
        });
    }

    float between(int video, int other) {
        return WORDS * mWords.get(video).similarity(mWords.get(other))
                + PATTERN * mPatterns.get(video).similarity(mPatterns.get(other)) + byTimeAndPicture(video, other);
    }

    /** @return how alike every video is to that one, itself 0 */
    float[] toEvery(int video) {
        float[] likeness = new float[mModified.length];
        mWords.addSimilarities(mWords.get(video), WORDS, likeness);
        mPatterns.addSimilarities(mPatterns.get(video), PATTERN, likeness);
        for (int other = 0; other < likeness.length; other++) likeness[other] += byTimeAndPicture(video, other);
        likeness[video] = 0;
        return likeness;
    }

    private float byTimeAndPicture(int video, int other) {
        float likeness = 0;
        if (mModified[video] > 0 && mModified[other] > 0)
            likeness = TIME / (1 + Math.abs(mModified[video] - mModified[other]) / HALF_TIME_SECONDS);
        if (mPictures[video] != null && mPictures[other] != null) {
            float cosine = product(mPictures[video], mPictures[other]) * mPictureScales[video] * mPictureScales[other];
            if (cosine > UNLIKE_PICTURES) likeness += PICTURE * (cosine - UNLIKE_PICTURES) / (1 - UNLIKE_PICTURES);
        }
        return likeness;
    }

    // kept in this form, which the Android runtime turns into vector instructions: it is most of the work
    private static int product(byte[] a, byte[] b) {
        int sum = 0;
        for (int i = 0; i < PictureEdges.LENGTH; i++) sum += a[i] * b[i];
        return sum;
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
