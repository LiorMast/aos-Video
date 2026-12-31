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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * Finds the library videos most like one of them, by their categories, the words of their file names and
 * how much videos of that kind are watched and liked, each part with its weight. Made once for a state
 * of the library; what is watched and liked is given for each ranking. Kept free of Android classes so
 * it can be unit tested.
 */
public final class RecommendationIndex {

    // a word that more videos have than this, and than this share of the library, tells nothing of them
    private static final int COMMON_WORD_VIDEOS = 50;
    private static final double COMMON_WORD_SHARE = 0.05;
    private static final int MIN_WORD_LETTERS = 3;

    // the parts of categories and names in what makes videos a group (VideoGroups)
    private static final double GROUP_CATEGORIES = 0.6;
    private static final double GROUP_NAMES = 0.4;

    /** A video of the library. */
    public static final class Item {
        final long id;
        final String path;
        final Collection<Long> categories;

        /**
         * @param path as the media library writes it (the _data column)
         * @param categories the ids of its categories, without duplicates
         */
        public Item(long id, String path, Collection<Long> categories) {
            this.id = id;
            this.path = path;
            this.categories = categories;
        }
    }

    private static final class Candidate {
        final long id;
        final boolean watched;
        final long score; // in millionths, so that equal matches are equal
        final long tieBreak;

        Candidate(long id, boolean watched, double score, long tieBreak) {
            this.id = id;
            this.watched = watched;
            this.score = Math.round(score * 1e6);
            this.tieBreak = tieBreak;
        }
    }

    private static final Comparator<Candidate> BEST_FIRST = Comparator.<Candidate, Boolean>comparing(c -> c.watched)
            .thenComparing(c -> c.score, Comparator.reverseOrder())
            .thenComparing(c -> c.tieBreak);

    private final long[] mIds;
    private final Map<String, Long> mIdsByPath = new HashMap<>();
    private final FeatureTable<Long> mCategories;
    private final FeatureTable<String> mWords;

    public RecommendationIndex(List<Item> videos) {
        mIds = new long[videos.size()];
        List<Collection<Long>> categories = new ArrayList<>();
        List<Set<String>> words = new ArrayList<>();
        for (int i = 0; i < mIds.length; i++) {
            Item video = videos.get(i);
            mIds[i] = video.id;
            mIdsByPath.put(video.path, video.id);
            categories.add(video.categories);
            words.add(words(video.path));
        }
        mCategories = new FeatureTable<>(categories, Integer.MAX_VALUE);
        mWords = wordTable(words);
    }

    public int size() {
        return mIds.length;
    }

    /** @return the ids of the videos at these paths, the ones that are not in the index left out */
    public List<Long> findIds(Collection<String> paths) {
        List<Long> ids = new ArrayList<>();
        for (String path : paths) {
            Long id = mIdsByPath.get(path);
            if (id != null) ids.add(id);
        }
        return ids;
    }

    /**
     * @param video with the categories it has now, which may not be the ones of the index
     * @param groups the group of each video by id, as group() gives them; empty to leave the habits out
     * @return the ids of the videos like that one, at most limit: the unwatched ones first, then the best
     * matches. Equal matches come in an order that is always the same for that video, and another for others.
     */
    public List<Long> rank(Item video, WatchingHabits habits, Map<Long, Integer> groups, Weights weights, int limit) {
        return rank(video, habits, groups, weights, limit, id -> true);
    }

    /** @param shown whether the video with that id may be among them: the others take no place */
    List<Long> rank(Item video, WatchingHabits habits, Map<Long, Integer> groups, Weights weights, int limit,
                    LongPredicate shown) {
        if (weights.areZero()) return Collections.emptyList();
        float[] byCategories = mCategories.similarities(mCategories.vector(video.categories));
        float[] byNames = mWords.similarities(mWords.vector(words(video.path)));
        Map<Integer, Double> tastes = habits.tasteByGroup(groups);
        boolean habitsAlone = weights.categories + weights.names == 0;
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < mIds.length; i++) {
            double alike = weights.categories * byCategories[i] + weights.names * byNames[i];
            // the habits choose among videos that are alike, they don't bring any other
            if (mIds[i] == video.id || !shown.test(mIds[i]) || (habitsAlone ? byCategories[i] + byNames[i] : alike) <= 0) continue;
            Integer group = groups.get(mIds[i]);
            double taste = group == null ? 0 : tastes.getOrDefault(group, 0.0);
            candidates.add(new Candidate(mIds[i], habits.isWatched(mIds[i]),
                    (alike + weights.habits * taste) / weights.sum(), mix(video.id, mIds[i])));
        }
        candidates.sort(BEST_FIRST);
        List<Long> ids = new ArrayList<>();
        for (Candidate candidate : candidates.subList(0, Math.min(limit, candidates.size()))) ids.add(candidate.id);
        return ids;
    }

    /** @return the group of each video by id, without the videos that are like no other */
    public Map<Long, Integer> group() {
        List<SparseVector> vectors = new ArrayList<>();
        for (int i = 0; i < mIds.length; i++) vectors.add(join(mCategories.get(i), mWords.get(i)));
        int[] groups = VideoGroups.group(vectors, mCategories.size() + mWords.size(), VideoGroups.countFor(mIds.length));
        Map<Long, Integer> byId = new HashMap<>();
        for (int i = 0; i < mIds.length; i++) if (groups[i] != VideoGroups.NONE) byId.put(mIds[i], groups[i]);
        return byId;
    }

    // the similarity of two joined vectors is the weighted mean of the two similarities
    private SparseVector join(SparseVector categories, SparseVector words) {
        int split = categories.features.length;
        int[] features = new int[split + words.features.length];
        float[] values = new float[features.length];
        for (int i = 0; i < features.length; i++) {
            features[i] = i < split ? categories.features[i] : mCategories.size() + words.features[i - split];
            values[i] = (float) (i < split ? Math.sqrt(GROUP_CATEGORIES) * categories.values[i]
                    : Math.sqrt(GROUP_NAMES) * words.values[i - split]);
        }
        return new SparseVector(features, values);
    }

    /** @return the words of the videos, without the ones that too many have */
    static FeatureTable<String> wordTable(List<Set<String>> words) {
        return new FeatureTable<>(words, (int) Math.max(COMMON_WORD_VIDEOS, words.size() * COMMON_WORD_SHARE));
    }

    /** @return the words of the file name, stemmed (CategoryNameMatcher.stem), without numbers nor extension */
    static Set<String> words(String path) {
        String name = CategoryNameMatcher.displayFileName(path);
        int extension = name.lastIndexOf('.');
        if (extension > 0) name = name.substring(0, extension);
        Set<String> words = new LinkedHashSet<>();
        for (String word : CategoryNameMatcher.wordsKey(withoutNumbers(name)).split(" "))
            if (word.length() >= MIN_WORD_LETTERS) words.add(word);
        return words;
    }

    // no regular expression: Android takes seconds to start one for each video of a large library
    private static String withoutNumbers(String name) {
        StringBuilder rest = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); ) {
            int c = name.codePointAt(i);
            rest.appendCodePoint(isNumber(c) ? ' ' : c);
            i += Character.charCount(c);
        }
        return rest.toString();
    }

    /** @return whether it is a digit or another number, e.g. a Roman one or a fraction */
    static boolean isNumber(int c) {
        int type = Character.getType(c);
        return type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }

    // a number that looks random but is always the same for the two ids (the end of SplitMix64)
    private static long mix(long id, long otherId) {
        long z = id * 0x9E3779B97F4A7C15L + otherId;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
