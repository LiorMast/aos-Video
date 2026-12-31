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

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.archos.mediacenter.video.utils.CategoryNameMatcher;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * How often the suggested categories are right, on a copy of a real library. Skipped unless one is given,
 * since it holds the names of the user's videos: never commit it, and print totals only.
 *
 * ./gradlew testNoamazonDebugUnitTest --tests '*CategorySuggestionsAccuracyTest' -i \
 *     -Dnova.test.suggestionsLibrary=/absolute/path/to/folder
 *
 * The folder has media.db, video_tags_db and app_image_thumbs/ (from the archives of build-apk.sh
 * --backup), and in earlier/, if any, video_tags_db files of the same library from before. They are copied
 * before they are opened. With the pictures file a device made (cache/category_suggestions/pictures of the
 * app) its values are used instead of the thumbnails, and with the screenshots, sounds and seen
 * files (files/category_suggestions/ of the app) those are compared too. doc/CATEGORY_SUGGESTIONS.md has the results
 * to compare with.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CategorySuggestionsAccuracyTest {

    private static final String LIBRARY = "nova.test.suggestionsLibrary";
    private static final int FOLDS = 5;
    private static final int LINKS = 15;
    private static final int FILL_ROUNDS = 5;
    private static final int FILL_ROUND = 20;
    // how many videos the page of a category has at most
    private static final int PAGE = 200;
    // of what spreading alone suggests
    private static final double LEAST_SPREAD = 0.01;
    private static final int[] NONE = {};
    private static final Pattern WORD = Pattern.compile("\\p{L}+");

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();

    // read once for all the tests
    private static List<byte[]> sPictures;

    private File mLibrary;
    private final List<VideoLikeness.Features> mVideos = new ArrayList<>();
    // the same without the words that a rule matches
    private final List<VideoLikeness.Features> mMasked = new ArrayList<>();
    private final List<Long> mCategoryIds = new ArrayList<>();
    private final Map<Long, Set<Long>> mLinks = new HashMap<>();
    // by path: the categories, with by_rule, and the ones the user took off
    private Map<String, Map<Long, Integer>> mTags;
    private Map<String, Set<Long>> mRefused;

    @Before
    public void readLibrary() throws IOException {
        String folder = System.getProperty(LIBRARY);
        assumeTrue("Set -D" + LIBRARY + " to run this test", folder != null && new File(folder, "media.db").isFile());
        mLibrary = new File(folder);
        SQLiteDatabase tags = open(new File(mLibrary, "video_tags_db"));
        mTags = readTags(tags);
        mRefused = new HashMap<>();
        for (String[] row : rows(tags, "SELECT path, category_id FROM video_category_exclusions"))
            mRefused.computeIfAbsent(row[0], path -> new HashSet<>()).add(Long.valueOf(row[1]));
        for (String[] row : rows(tags, "SELECT from_id, to_id FROM category_links"))
            mLinks.computeIfAbsent(Long.valueOf(row[0]), id -> new HashSet<>()).add(Long.valueOf(row[1]));
        List<Rules> rules = new ArrayList<>();
        for (String[] row : rows(tags, "SELECT _id, name FROM categories")) {
            mCategoryIds.add(Long.valueOf(row[0]));
            rules.add(new Rules(row[1], rows(tags, "SELECT string, regex FROM category_strings WHERE exclude = 0"
                    + " AND category_id = " + row[0])));
        }
        SQLiteDatabase media = open(new File(mLibrary, "media.db"));
        Map<String, String> thumbnails = new HashMap<>();
        for (String[] row : rows(media, "SELECT video_id, _data FROM videothumbnails WHERE _data IS NOT NULL"))
            thumbnails.put(row[0], new File(row[1]).getName());
        List<String[]> files = rows(media, "SELECT _id, _data, width, height, _size, date_modified FROM files"
                + " WHERE media_type = 3 AND volume_hidden = 0 ORDER BY _id");
        File made = new File(mLibrary, "pictures");
        Map<String, byte[]> device = made.isFile() ? new RecordFile(made).read() : null;
        if (sPictures == null) sPictures = files.parallelStream().map(row -> !thumbnails.containsKey(row[0]) ? null
                : device != null ? device.get(thumbnails.get(row[0]))
                : PictureEdges.read(new File(mLibrary, "app_image_thumbs/" + thumbnails.get(row[0])))).collect(Collectors.toList());
        Map<String, byte[]> screenshots = new SavedScreenshots(mLibrary).read();
        Map<String, byte[]> sounds = Sounds.saved(mLibrary).read();
        Map<String, byte[]> seen = PictureModel.saved(mLibrary).read();
        for (int i = 0; i < files.size(); i++) {
            String[] row = files.get(i);
            String key = SavedScreenshots.key(row[1], size(row));
            byte[] taken = known(screenshots.get(key));
            byte[] heard = known(sounds.get(key));
            byte[] shown = known(seen.get(key));
            mVideos.add(features(row, row[1], sPictures.get(i), taken, heard, shown));
            mMasked.add(features(row, mask(row[1], rules), sPictures.get(i), taken, heard, shown));
        }
        System.out.printf("%d videos, %d with a thumbnail, %d with screenshots, %d with sound,"
                        + " %d whose thumbnail was looked at, %d categories%n", mVideos.size(),
                sPictures.stream().filter(picture -> picture != null).count(),
                mVideos.stream().filter(video -> video.screenshots != null).count(),
                mVideos.stream().filter(video -> video.sound != null).count(),
                mVideos.stream().filter(video -> video.seen != null).count(), mCategoryIds.size());
    }

    /** Every category of a fifth of the videos hidden at a time: are they found again? */
    @Test
    public void findsTheCategoriesOfVideosAgain() {
        int[][] all = categories(mTags);
        for (boolean masked : new boolean[]{false, true}) {
            Score score = new Score();
            for (int fold = 0; fold < FOLDS; fold++) {
                int[] folds = folds();
                int[][] known = all.clone();
                for (int video = 0; video < known.length; video++) if (folds[video] == fold) known[video] = NONE;
                float[][] confidences = suggest(videos(folds, fold, masked), known);
                for (int video = 0; video < known.length; video++)
                    if (folds[video] == fold && all[video].length > 0) score.add(confidences[video], all[video]);
            }
            score.print(masked ? "all categories hidden, without the words of the rules" : "all categories hidden");
            assertTrue(score.first() > 0.5);
        }
    }

    /** One category the user gave by hand hidden, on a fifth of the videos at a time: is it found again? */
    @Test
    public void findsTheMissingCategoryOfVideos() {
        int[][] all = categories(mTags);
        Random random = new Random(1);
        int[] hidden = new int[all.length];
        for (int video = 0; video < all.length; video++) {
            Map<Long, Integer> tags = mTags.getOrDefault(mVideos.get(video).path, Collections.emptyMap());
            List<Integer> able = new ArrayList<>();
            for (int category : all[video]) {
                Set<Long> others = new HashSet<>(tags.keySet());
                others.remove(mCategoryIds.get(category));
                if (tags.getOrDefault(mCategoryIds.get(category), 1) == 0 && !others.isEmpty()
                        && !withLinks(others, mVideos.get(video).path).contains(mCategoryIds.get(category))) able.add(category);
            }
            hidden[video] = able.isEmpty() ? -1 : able.get(random.nextInt(able.size()));
        }
        Score score = new Score();
        int[] folds = folds();
        for (int fold = 0; fold < FOLDS; fold++) {
            int[][] known = all.clone();
            for (int video = 0; video < known.length; video++) {
                int without = hidden[video];
                if (folds[video] == fold && without >= 0) known[video] = Arrays.stream(all[video]).filter(c -> c != without).toArray();
            }
            float[][] confidences = suggest(videos(folds, fold, true), known);
            for (int video = 0; video < known.length; video++)
                if (folds[video] == fold && hidden[video] >= 0) score.add(confidences[video], new int[]{hidden[video]});
        }
        score.print("one category hidden");
        assertTrue(score.first() > 0.3);
    }

    /** With the tags of an earlier day and the rules: are the categories the user gave since suggested? */
    @Test
    public void findsTheCategoriesTheUserGaveSince() throws IOException {
        File[] earlier = new File(mLibrary, "earlier").listFiles();
        assumeTrue("no earlier tags", earlier != null && earlier.length > 0);
        Arrays.sort(earlier);
        for (File file : earlier) {
            if (file.getName().contains("-")) continue; // SQLite's own files
            Map<String, Map<Long, Integer>> before = readTags(open(file));
            // the categories there were on that day, the only ones that count
            Set<Long> existing = new HashSet<>();
            for (Map<Long, Integer> tags : before.values()) existing.addAll(tags.keySet());
            int[][] known = new int[mVideos.size()][];
            int[][] since = new int[known.length][];
            for (int video = 0; video < known.length; video++) {
                String path = mVideos.get(video).path;
                Map<Long, Integer> now = mTags.getOrDefault(path, Collections.emptyMap());
                Set<Long> had = new HashSet<>(before.getOrDefault(path, Collections.emptyMap()).keySet());
                for (Long id : now.keySet()) if (now.get(id) == 1) had.add(id);
                had.retainAll(existing);
                had = withLinks(had, path);
                had.retainAll(existing);
                Set<Long> given = new HashSet<>(now.keySet());
                given.removeAll(had);
                given.retainAll(existing);
                known[video] = indexes(had);
                since[video] = indexes(given);
            }
            float[][] confidences = suggest(mVideos, known);
            Score without = new Score();
            Score with = new Score();
            for (int video = 0; video < known.length; video++)
                if (since[video].length > 0) (known[video].length == 0 ? without : with).add(confidences[video], since[video]);
            without.print("given since " + file.getName() + ", to videos without categories");
            with.print("given since " + file.getName() + ", to videos with categories");
        }
    }

    /**
     * The categories of 3000 videos hidden, and the wrong suggestions of half of them refused: are the ones of
     * the other half better?
     */
    @Test
    public void learnsFromWhatTheUserRefuses() {
        int[][] all = categories(mTags);
        List<Integer> hidden = IntStream.range(0, all.length).filter(video -> all[video].length > 0).boxed().collect(Collectors.toList());
        Collections.shuffle(hidden, new Random(3));
        hidden = hidden.subList(0, Math.min(3000, hidden.size()));
        int[][] known = all.clone();
        List<VideoLikeness.Features> videos = new ArrayList<>(mVideos);
        for (int video : hidden) {
            known[video] = NONE;
            videos.set(video, mMasked.get(video));
        }
        List<Neighbours> closest = closest(videos);
        int[][] refused = new int[all.length][0];
        float[][] before = suggest(closest, known, refused);
        List<Integer> reviewed = hidden.subList(0, hidden.size() / 2);
        List<Integer> others = hidden.subList(hidden.size() / 2, hidden.size());
        for (int video : reviewed) {
            Set<Integer> right = Arrays.stream(all[video]).boxed().collect(Collectors.toSet());
            refused[video] = IntStream.range(0, before[video].length)
                    .filter(category -> before[video][category] >= CategorySuggestions.getLimit(0) && !right.contains(category)).toArray();
        }
        float[][] after = suggest(closest, known, refused);
        Score without = new Score();
        Score with = new Score();
        for (int video : others) {
            without.add(before[video], all[video]);
            with.add(after[video], all[video]);
        }
        without.print("nothing refused");
        with.print(Arrays.stream(refused).mapToInt(categories -> categories.length).sum() + " refused");
        assertTrue(with.first() > without.first() - 0.005);
    }

    /**
     * A category with only a few of its videos left: are the others found again, the ones to look at first in
     * front? In rounds, as the user goes: the right ones are added, the wrong ones refused, then it looks again.
     */
    @Test
    public void fillsANewCategory() {
        int[][] all = categories(mTags);
        VideoLikeness likeness = new VideoLikeness(mMasked);
        List<Neighbours> closest = closest(likeness);
        for (int left : new int[]{1, 3, 10}) {
            Filling[] totals = new Filling[2];
            for (boolean compared : new boolean[]{false, true}) {
                Filling total = IntStream.range(0, mCategoryIds.size()).parallel()
                        .mapToObj(category -> fill(likeness, closest, all, category, left, compared)).reduce(new Filling(), Filling::plus);
                total.print(left + " left, " + (compared ? "spread and compared" : "spread only"));
                totals[compared ? 1 : 0] = total;
            }
            assertTrue("comparing finds more", Arrays.stream(totals[1].right).sum() > Arrays.stream(totals[0].right).sum());
            assertTrue("looking again finds more", totals[1].right[1] > totals[1].rightAtOnce[1]);
        }
    }

    /** @param compared whether the videos are compared with the ones of the category too, as on its page */
    private Filling fill(VideoLikeness likeness, List<Neighbours> closest, int[][] all, int category, int left, boolean compared) {
        Filling filling = new Filling();
        List<Integer> members = IntStream.range(0, all.length)
                .filter(video -> Arrays.stream(all[video]).anyMatch(id -> id == category)).boxed().collect(Collectors.toList());
        if (members.size() < left + FILL_ROUND) return filling;
        filling.categories = 1;
        Collections.shuffle(members, new Random(category));
        Set<Integer> hidden = new HashSet<>(members.subList(left, members.size()));
        int[][] known = all.clone();
        for (int video : hidden) known[video] = Arrays.stream(all[video]).filter(id -> id != category).toArray();
        int[][] refused = new int[all.length][0];
        for (int round = 0; round < FILL_ROUNDS; round++) {
            LabelSpreading spreading = new LabelSpreading(closest, known, refused, mCategoryIds.size());
            double[] sure = compared ? CategoryLikeness.of(likeness, members.stream().filter(video -> known[video] == all[video])
                    .mapToInt(video -> video).toArray(), IntStream.range(0, all.length).filter(video -> refused[video].length > 0).toArray())
                    : new double[all.length];
            for (int video = 0; video < sure.length; video++) sure[video] += spreading.confidence(video, category);
            double least = compared ? CategorySuggestions.LIKELY : LEAST_SPREAD;
            List<Integer> found = IntStream.range(0, all.length).filter(video -> sure[video] >= least
                            && refused[video].length == 0 && Arrays.stream(known[video]).noneMatch(id -> id == category))
                    .boxed().sorted((a, b) -> Double.compare(sure[b], sure[a])).limit(PAGE).collect(Collectors.toList());
            if (round == 0) {
                filling.found = found.size();
                filling.rightOfFound = (int) found.stream().filter(hidden::contains).count();
                for (int i = 0; i < FILL_ROUNDS * FILL_ROUND && i < found.size(); i++)
                    if (hidden.contains(found.get(i))) filling.rightAtOnce[i / FILL_ROUND]++;
            }
            for (int video : found.subList(0, Math.min(FILL_ROUND, found.size()))) {
                filling.shown[round]++;
                if (hidden.contains(video)) {
                    filling.right[round]++;
                    known[video] = all[video];
                } else {
                    refused[video] = new int[]{category};
                }
            }
        }
        return filling;
    }

    /** How often what is suggested to fill a category is right. */
    private static final class Filling {
        private int categories;
        // what there is to look at from the start
        private int found;
        private int rightOfFound;
        // by round, looking again after each one or not
        private final int[] shown = new int[FILL_ROUNDS];
        private final int[] right = new int[FILL_ROUNDS];
        private final int[] rightAtOnce = new int[FILL_ROUNDS];

        Filling plus(Filling other) {
            Filling sum = new Filling();
            sum.categories = categories + other.categories;
            sum.found = found + other.found;
            sum.rightOfFound = rightOfFound + other.rightOfFound;
            for (int i = 0; i < FILL_ROUNDS; i++) {
                sum.shown[i] = shown[i] + other.shown[i];
                sum.right[i] = right[i] + other.right[i];
                sum.rightAtOnce[i] = rightAtOnce[i] + other.rightAtOnce[i];
            }
            return sum;
        }

        void print(String title) {
            System.out.printf(Locale.ROOT, "%s, %d categories: %d found, %.0f%% right; by round, of %s: %s right, without looking again %s%n",
                    title, categories, found, 100.0 * rightOfFound / Math.max(1, found), Arrays.toString(shown),
                    Arrays.toString(right), Arrays.toString(rightAtOnce));
        }
    }

    private static List<Neighbours> closest(List<VideoLikeness.Features> videos) {
        return closest(new VideoLikeness(videos));
    }

    private static List<Neighbours> closest(VideoLikeness likeness) {
        return IntStream.range(0, likeness.size()).parallel()
                .mapToObj(video -> likeness.closest(video, LINKS)).collect(Collectors.toList());
    }

    private static float[][] suggest(List<VideoLikeness.Features> videos, int[][] categories) {
        return suggest(closest(videos), categories, new int[categories.length][0]);
    }

    private static float[][] suggest(List<Neighbours> closest, int[][] categories, int[][] refused) {
        int count = Arrays.stream(categories).flatMapToInt(Arrays::stream).max().orElse(0) + 1;
        LabelSpreading spreading = new LabelSpreading(closest, categories, refused, count);
        return IntStream.range(0, categories.length).mapToObj(spreading::confidences).toArray(float[][]::new);
    }

    /** How often the suggestions are right: the first one, and the ones that are that sure. */
    private static final class Score {
        private static final float[] SURE = {0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f};
        private int mCount;
        private int mFirst;
        private final int[] mSure = new int[SURE.length];
        private final int[] mSureRight = new int[SURE.length];
        private final Map<Integer, Integer> mCounts = new HashMap<>();

        void add(float[] confidences, int[] right) {
            Set<Integer> expected = Arrays.stream(right).boxed().collect(Collectors.toSet());
            int first = 0;
            for (int category = 0; category < confidences.length; category++) {
                if (confidences[category] > confidences[first]) first = category;
                for (int i = 0; i < SURE.length; i++) {
                    if (confidences[category] < SURE[i]) continue;
                    mSure[i]++;
                    if (expected.contains(category)) mSureRight[i]++;
                }
            }
            mCount++;
            if (expected.contains(first)) mFirst++;
            for (int category : right) mCounts.merge(category, 1, Integer::sum);
        }

        double first() {
            return (double) mFirst / mCount;
        }

        void print(String name) {
            StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%s: %d videos, first suggestion %.1f%% right,"
                    + " always the most common %.1f%%", name, mCount, 100 * first(), 100.0 * Collections.max(mCounts.values()) / mCount));
            for (int i = 0; i < SURE.length; i++) text.append(String.format(Locale.ROOT, "; from %.0f%%: %.0f%% of %d",
                    100 * SURE[i], 100.0 * mSureRight[i] / Math.max(1, mSure[i]), mSure[i]));
            System.out.println(text);
        }
    }

    private int[] folds() {
        Random random = new Random(7);
        return mVideos.stream().mapToInt(video -> random.nextInt(FOLDS)).toArray();
    }

    private List<VideoLikeness.Features> videos(int[] folds, int fold, boolean masked) {
        return IntStream.range(0, folds.length).mapToObj(i -> (masked && folds[i] == fold ? mMasked : mVideos).get(i))
                .collect(Collectors.toList());
    }

    private int[][] categories(Map<String, Map<Long, Integer>> tags) {
        return mVideos.stream().map(video -> indexes(tags.getOrDefault(video.path, Collections.emptyMap()).keySet()))
                .toArray(int[][]::new);
    }

    private int[] indexes(Collection<Long> ids) {
        return ids.stream().mapToInt(mCategoryIds::indexOf).filter(index -> index >= 0).sorted().toArray();
    }

    private Set<Long> withLinks(Set<Long> ids, String path) {
        Set<Long> all = new LinkedHashSet<>(ids);
        Deque<Long> next = new ArrayDeque<>(ids);
        while (!next.isEmpty())
            for (Long id : mLinks.getOrDefault(next.poll(), Collections.emptySet()))
                if (!mRefused.getOrDefault(path, Collections.emptySet()).contains(id) && all.add(id)) next.add(id);
        return all;
    }

    /** The words a category's rules look for in file names: its name and its strings. */
    private static final class Rules {
        private final String mName;
        private final List<String> mStrings = new ArrayList<>();
        private final List<Pattern> mRegexes = new ArrayList<>();

        Rules(String name, List<String[]> strings) {
            mName = CategoryNameMatcher.wordsKey(name);
            for (String[] string : strings) {
                if (string[1].equals("1")) mRegexes.add(CategoryNameMatcher.compileRegex(string[0]));
                else mStrings.add(CategoryNameMatcher.fold(string[0]));
            }
        }

        boolean matches(String name, String word) {
            String key = CategoryNameMatcher.wordsKey(word);
            if (!key.trim().isEmpty() && !mName.isEmpty() && mName.contains(key)
                    && CategoryNameMatcher.wordsKey(name).contains(mName)) return true;
            String folded = CategoryNameMatcher.fold(word);
            for (String string : mStrings)
                if (CategoryNameMatcher.fold(name).contains(string) && (string.contains(folded) || folded.contains(string))) return true;
            for (Pattern regex : mRegexes) if (CategoryNameMatcher.regexMatchesName(regex, word)) return true;
            return false;
        }
    }

    /** @return the path with the words a rule matches replaced by letters no other video has */
    private static String mask(String path, List<Rules> rules) {
        String name = CategoryNameMatcher.displayFileName(path);
        int extension = name.lastIndexOf('.');
        Matcher words = WORD.matcher(extension > 0 ? name.substring(0, extension) : name);
        StringBuilder masked = new StringBuilder();
        while (words.find()) {
            boolean ruled = rules.stream().anyMatch(rule -> rule.matches(name, words.group()));
            words.appendReplacement(masked, ruled ? "q" : Matcher.quoteReplacement(words.group()));
        }
        words.appendTail(masked);
        return "/" + masked.toString().replace('/', ' ') + (extension > 0 ? name.substring(extension) : "");
    }

    private static byte[] known(byte[] values) {
        return values == null || values.length == 0 ? null : values;
    }

    private static VideoLikeness.Features features(String[] row, String path, byte[] picture, byte[] screenshots,
                                                   byte[] sound, byte[] seen) {
        return new VideoLikeness.Features(path, number(row[2]), number(row[3]), size(row),
                Long.parseLong(row[5] == null ? "0" : row[5]), picture, screenshots, sound, seen);
    }

    private static long size(String[] row) {
        return row[4] == null ? 0 : Long.parseLong(row[4]);
    }

    private static int number(String text) {
        return text == null ? 0 : Integer.parseInt(text);
    }

    private static Map<String, Map<Long, Integer>> readTags(SQLiteDatabase db) {
        Map<String, Map<Long, Integer>> tags = new HashMap<>();
        for (String[] row : rows(db, "SELECT path, category_id, by_rule FROM video_categories"))
            tags.computeIfAbsent(row[0], path -> new HashMap<>()).put(Long.valueOf(row[1]), Integer.valueOf(row[2]));
        return tags;
    }

    private static List<String[]> rows(SQLiteDatabase db, String sql) {
        List<String[]> rows = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) {
                String[] row = new String[c.getColumnCount()];
                for (int i = 0; i < row.length; i++) row[i] = c.getString(i);
                rows.add(row);
            }
        }
        return rows;
    }

    private SQLiteDatabase open(File file) throws IOException {
        File copy = new File(mFolder.newFolder(), "db");
        Files.copy(file.toPath(), copy.toPath());
        return SQLiteDatabase.openDatabase(copy.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
    }
}
