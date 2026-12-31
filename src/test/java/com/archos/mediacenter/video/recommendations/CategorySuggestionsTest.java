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
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.view.ContextThemeWrapper;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.VideoOpenHelper;
import com.archos.mediaprovider.video.VideoProvider;
import com.archos.mediaprovider.video.VideoStore;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.archos.mediacenter.video.recommendations.TestLibrary.await;
import static com.archos.mediacenter.video.recommendations.TestLibrary.ids;
import static com.archos.mediacenter.video.recommendations.TestLibrary.names;
import static com.archos.mediacenter.video.recommendations.TestLibrary.path;
import static com.archos.mediacenter.video.recommendations.TestLibrary.set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Suggestions over the real databases. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CategorySuggestionsTest {

    @Rule
    public final TestLibrary mLibrary = new TestLibrary();
    private Context mContext;
    private VideoTagsDb mTags;

    @Before
    public void setUp() {
        mContext = mLibrary.context;
        mTags = mLibrary.tags;
        // 20 videos of each kind, with their categories
        for (int i = 0; i < 20; i++) {
            addVideo(100 + i, "beach", "Trips", "Summer");
            addVideo(200 + i, "tennis", "Sport");
        }
    }

    private void addVideo(long id, String word, String... categories) {
        mLibrary.addVideo(id, word, categories);
    }

    private long id(String category) {
        return mLibrary.id(category);
    }

    private Set<String> suggested(String word, long id) {
        return names(CategorySuggestions.forVideo(mContext, path(word, id)));
    }

    private void setAutomatic(boolean automatic) {
        CategorySuggestions.setAutomatic(mContext, automatic);
    }

    @Test
    public void aVideoWithoutCategoriesGetsTheOnesOfTheVideosLikeIt() {
        addVideo(1, "beach");
        addVideo(2, "tennis");
        assertEquals(set("Trips", "Summer"), suggested("beach", 1));
        assertEquals(set("Sport"), suggested("tennis", 2));
    }

    @Test
    public void aVideoWithCategoriesGetsTheMissingOnesOnly() {
        addVideo(1, "beach", "Trips");
        assertEquals(set("Summer"), suggested("beach", 1));
        assertEquals("nothing is missing", set(), suggested("beach", 101));
    }

    @Test
    public void aCategoryTheUserTookOffIsNotSuggested() {
        addVideo(1, "beach", "Trips", "Summer");
        mTags.removeFromCategory(mContext, path("beach", 1), id("Trips"));
        mTags.removeFromCategory(mContext, path("beach", 1), id("Summer"));
        assertEquals(set(), suggested("beach", 1));
    }

    @Test
    public void aCategoryRefusedForVideosLikeItIsNotSuggested() {
        for (int i = 1; i <= 7; i++) addVideo(i, "beach");
        assertEquals(set("Trips", "Summer"), suggested("beach", 7));
        Map<String, List<Long>> refused = new HashMap<>();
        for (int i = 1; i <= 6; i++) refused.put(path("beach", i), Collections.singletonList(id("Trips")));
        VideoTagsDb.Undo undo = mTags.refuse(mContext, refused);
        assertEquals(set("Summer"), suggested("beach", 7));
        mTags.undo(mContext, undo);
        assertEquals(set("Trips", "Summer"), suggested("beach", 7));
    }

    @Test
    public void aVideoGetsSuggestionsHoweverManyCategoriesItHas() {
        // the more it has, the less sure any other one looks
        assertEquals(0.3f, CategorySuggestions.getLimit(0), 0);
        assertEquals(0.3f, CategorySuggestions.getLimit(3), 0);
        assertEquals(0.2f, CategorySuggestions.getLimit(4), 0);
        assertEquals(0.2f, CategorySuggestions.getLimit(10), 0);
    }

    @Test
    public void aNewCategoryGetsItsVideosFromTheOneItHasTheMostAlikeFirst() {
        for (int i = 301; i <= 310; i++) mLibrary.addVideo(i, "sail");
        mLibrary.tags.addToCategory(mContext, path("sail", 301), "Boats");
        List<Long> found = CategorySuggestions.forCategory(mContext, mLibrary.id("Boats"), "1", 100);
        assertEquals(set(302L, 303L, 304L, 305L, 306L, 307L, 308L, 309L, 310L), new HashSet<>(found));
        assertEquals("only so many", found.subList(0, 4), CategorySuggestions.forCategory(mContext, mLibrary.id("Boats"), "1", 4));
        assertEquals("among the ones that are kept", found.stream().filter(id -> id > 305).limit(2).collect(Collectors.toList()),
                CategorySuggestions.forCategory(mContext, mLibrary.id("Boats"), "_id > 305", 2));
        assertEquals("a category that is gone", Collections.emptyList(), CategorySuggestions.forCategory(mContext, 999, "1", 100));
    }

    @Test
    public void whatWasAddedAutomaticallyIsNoExampleForTheCategory() {
        for (int i = 301; i <= 305; i++) mLibrary.addVideo(i, "sail");
        for (int i = 401; i <= 405; i++) mLibrary.addVideo(i, "zeppelin");
        mLibrary.tags.addToCategory(mContext, path("sail", 301), "Boats");
        long boats = mLibrary.id("Boats");
        List<Long> before = CategorySuggestions.forCategory(mContext, boats, "1", 100);
        assertEquals(302L, (long) before.get(0));
        mLibrary.tags.addAutomatic(mContext, Collections.singletonMap(path("zeppelin", 401), boats));
        before.remove(401L);
        assertEquals(before, CategorySuggestions.forCategory(mContext, boats, "1", 100));
    }

    @Test
    public void refusingManyVideosLeavesTheOthersToSuggestForTheCategory() {
        for (int i = 301; i <= 330; i++) mLibrary.addVideo(i, "sail");
        for (int i = 301; i <= 303; i++) mLibrary.tags.addToCategory(mContext, path("sail", i), "Boats");
        long boats = mLibrary.id("Boats");
        // others that are nothing like them: only what refusing tells of the category everywhere counts here
        Map<String, List<Long>> refused = new HashMap<>();
        for (int i = 401; i <= 440; i++) {
            mLibrary.addVideo(i, "zeppelin");
            refused.put(path("zeppelin", i), Collections.singletonList(boats));
        }
        List<Long> before = CategorySuggestions.forCategory(mContext, boats, "1", 100);
        assertEquals(27, before.size());
        mLibrary.tags.refuse(mContext, refused);
        assertEquals(before, CategorySuggestions.forCategory(mContext, boats, "1", 100));
        assertEquals("not sure enough anywhere else", set(), names(CategorySuggestions.forVideo(mContext, path("sail", 310))));
    }

    @Test
    public void whatChangesIsTakenIntoAccount() {
        addVideo(1, "beach");
        assertEquals(set("Trips", "Summer"), suggested("beach", 1));
        mTags.addToCategory(mContext, path("beach", 1), "Trips");
        assertEquals(set("Summer"), suggested("beach", 1));
        addVideo(2, "tennis");
        assertEquals(set("Sport"), suggested("tennis", 2));
    }

    @Test
    public void nothingIsSuggestedForAVideoThatIsNotInTheLibraryOrLikeNoOther() {
        assertEquals(set(), suggested("beach", 999));
        addVideo(1, "xyz");
        assertEquals(set(), suggested("xyz", 1));
    }

    @Test
    public void automaticCategoriesDoNotSpread() {
        // all the videos of the word are in the category automatically: nobody said they belong there
        for (int i = 1; i <= 10; i++) {
            addVideo(i, "sunrise");
            mTags.addAutomatic(mContext, Collections.singletonMap(path("sunrise", i), id("Trips")));
        }
        addVideo(11, "sunrise");
        assertEquals(set(), suggested("sunrise", 11));
    }

    @Test
    public void theReviewHasTheVideosWithAndWithoutCategoriesInGroups() {
        for (int i = 1; i <= 7; i++) addVideo(i, "beach");
        for (int i = 11; i <= 15; i++) addVideo(i, "tennis");
        addVideo(21, "xyz");
        for (int i = 31; i <= 36; i++) addVideo(i, "beach", "Trips");
        CategorySuggestions.Review review = CategorySuggestions.review(mContext);

        List<ReviewGroup> without = review.withoutCategories;
        assertEquals(3, without.size());
        assertEquals(set(1L, 2L, 3L, 4L, 5L, 6L, 7L), ids(without.get(0).videos));
        assertEquals(set("Trips", "Summer"), names(without.get(0).suggestions));
        assertEquals(7, without.get(0).ticked.size());
        assertEquals(set(11L, 12L, 13L, 14L, 15L), ids(without.get(1).videos));
        assertEquals("the one without a suggestion is last", Collections.singleton(21L), ids(without.get(2).videos));
        assertTrue(without.get(2).suggestions.isEmpty());
        assertTrue(without.get(2).ticked.isEmpty());

        assertEquals(1, review.withCategories.size());
        assertEquals(set(31L, 32L, 33L, 34L, 35L, 36L), ids(review.withCategories.get(0).videos));
        assertEquals(set("Summer"), names(review.withCategories.get(0).suggestions));
        assertTrue(review.added.isEmpty());
    }

    @Test
    public void noGroupHasMoreVideosThanTheUserChose() {
        for (int i = 1; i <= 25; i++) addVideo(i, "beach");
        for (int i = 31; i <= 42; i++) addVideo(i, "x" + "y".repeat(i));
        assertEquals(10, CategorySuggestions.getGroupSize(mContext));
        assertGroups(1, 10);
        CategorySuggestions.setGroupSize(mContext, 50);
        assertGroups(11, 50);
        CategorySuggestions.setGroupSize(mContext, 2);
        assertGroups(1, 2);
    }

    // the size of the biggest group with a suggestion and of the biggest one without, and that no video is missing
    private void assertGroups(int atLeast, int atMost) {
        List<ReviewGroup> groups = CategorySuggestions.review(mContext).withoutCategories;
        Set<Long> all = new HashSet<>();
        for (ReviewGroup group : groups) assertTrue(all.addAll(ids(group.videos)));
        assertEquals(37, all.size());
        for (boolean suggested : new boolean[]{true, false}) {
            int biggest = groups.stream().filter(group -> !group.suggestions.isEmpty() == suggested)
                    .mapToInt(group -> group.videos.size()).max().orElse(0);
            assertTrue(biggest + " videos", biggest >= atLeast && biggest <= atMost);
        }
    }

    @Test
    public void aHiddenVideoIsNotToReview() {
        addVideo(1, "beach");
        addVideo(2, "beach");
        ContentValues hidden = new ContentValues();
        hidden.put(VideoStore.Video.VideoColumns.ARCHOS_HIDDEN_BY_USER, 1);
        mLibrary.db.update(VideoOpenHelper.FILES_TABLE_NAME, hidden, "_id = 2", null);
        List<ReviewGroup> groups = CategorySuggestions.review(mContext).withoutCategories;
        assertEquals(1, groups.size());
        assertEquals(Collections.singleton(1L), ids(groups.get(0).videos));
        assertEquals(Collections.singleton(path("beach", 1)), groups.get(0).ticked);
    }

    @Test
    public void nothingIsAddedUnlessTheSwitchIsOn() {
        addVideo(1, "tennis");
        assertFalse(CategorySuggestions.isAutomatic(mContext));
        assertEquals(0, CategorySuggestions.addAutomatically(mContext));
        assertEquals(set(), names(mTags.getCategories(mContext, path("tennis", 1))));
    }

    @Test
    public void theSureOnesAreAddedToVideosWithoutCategoriesAndCanBeReviewed() {
        addVideo(1, "tennis");
        addVideo(2, "beach", "Trips");
        addVideo(3, "xyz");
        setAutomatic(true);
        assertEquals(1, CategorySuggestions.addAutomatically(mContext));
        assertEquals(set("Sport"), names(mTags.getCategories(mContext, path("tennis", 1))));
        assertEquals("has one already", set("Trips"), names(mTags.getCategories(mContext, path("beach", 2))));
        assertEquals(set(), names(mTags.getCategories(mContext, path("xyz", 3))));

        CategorySuggestions.Review review = CategorySuggestions.review(mContext);
        assertEquals(1, review.added.size());
        assertEquals(Collections.singleton(1L), ids(review.added.get(0).videos));
        assertEquals(set("Sport"), names(review.added.get(0).suggestions));
        assertEquals(Collections.singleton(path("tennis", 1)), review.added.get(0).ticked);

        // removed: not added again
        mTags.removeAutomatic(mContext, Collections.singletonList(path("tennis", 1)));
        assertEquals(0, CategorySuggestions.addAutomatically(mContext));
        assertTrue(CategorySuggestions.review(mContext).added.isEmpty());
    }

    @Test
    public void aSuggestionThatIsOnlyQuiteSureIsNotAdded() {
        addVideo(1, "tennis");
        // refused for videos that are not like it: a little less sure everywhere
        Map<String, List<Long>> refused = new HashMap<>();
        for (int i = 0; i < 5; i++) refused.put(path("beach", 100 + i), Collections.singletonList(id("Sport")));
        VideoTagsDb.Undo undo = mTags.refuse(mContext, refused);
        setAutomatic(true);
        assertEquals(0, CategorySuggestions.addAutomatically(mContext));
        List<ReviewGroup> groups = CategorySuggestions.review(mContext).withoutCategories;
        assertEquals("sure enough to be ticked", Collections.singleton(path("tennis", 1)), groups.get(0).ticked);
        mTags.undo(mContext, undo);
        assertEquals(1, CategorySuggestions.addAutomatically(mContext));
    }

    @Test
    public void nothingIsWorkedOutAgainUntilSomethingChanges() {
        addVideo(1, "tennis");
        setAutomatic(true);
        assertEquals(1, CategorySuggestions.addAutomatically(mContext));
        CategorySuggestions.forget(); // the app starts again
        AtomicInteger read = new AtomicInteger();
        RecommendationsTest.LibraryProvider.sOnQuery = columns -> {
            if (Arrays.asList(columns).contains(VideoStore.MediaColumns.DATA)) read.incrementAndGet();
        };
        assertEquals(0, CategorySuggestions.addAutomatically(mContext));
        assertEquals("the videos were read", 0, read.get());
        addVideo(2, "tennis");
        assertEquals(1, CategorySuggestions.addAutomatically(mContext));
    }

    @Test
    public void theFileNameRulesComeBeforeTheAutomaticOnes() {
        addVideo(1, "tennis");
        mTags.addString(mContext, id("Summer"), "tennis------1.");
        setAutomatic(true);
        assertEquals(0, CategorySuggestions.addAutomatically(mContext));
        assertEquals(set("Summer"), names(mTags.getCategories(mContext, path("tennis", 1))));
        assertTrue(mTags.getAutomatic(mContext).isEmpty());
    }

    @Test
    public void theThumbnailsThatAreThereAreCompared() throws IOException {
        // told apart by what they look like only
        for (long id = 1; id <= 40; id++) {
            addVideo(id, "x" + "y".repeat((int) id), id % 2 == 0 ? new String[]{"Even"} : new String[]{"Odd"});
            mLibrary.addThumbnail(id, id % 2 == 0);
        }
        addVideo(50, "z");
        mLibrary.addThumbnail(50, true);
        assertEquals(set("Even"), suggested("z", 50));
    }

    @Test
    public void theScreenshotsThatWereTakenAreCompared() throws IOException {
        // told apart by how they begin only
        assertEquals(set("Odd"), suggestedOnceRead(new SavedScreenshots(ScreenshotsJob.getFolder(mContext)), even -> {
            byte[] values = new byte[Screenshots.LENGTH];
            // the second picture, black but for every other cell
            for (int i = 0; i < PictureEdges.LENGTH; i++)
                values[PictureEdges.LENGTH + i] = (byte) (i / 8 % 2 == 0 == even ? 200 : 0);
            return values;
        }));
    }

    @Test
    public void whatTheVideosSoundLikeIsCompared() throws IOException {
        assertEquals(set("Odd"), suggestedOnceRead(Sounds.saved(ScreenshotsJob.getFolder(mContext)), even -> {
            byte[] values = new byte[Sounds.LENGTH];
            for (int i = 0; i < values.length; i++) values[i] = (byte) (i % 2 == 0 == even ? 200 : 50);
            return values;
        }));
    }

    @Test
    public void whatTheThumbnailsShowIsCompared() throws IOException {
        assertEquals(set("Odd"), suggestedOnceRead(PictureModel.saved(ScreenshotsJob.getFolder(mContext)), even -> {
            byte[] values = new byte[PictureModel.LENGTH];
            for (int i = 0; i < values.length; i++) values[i] = (byte) (i % 2 == 0 == even ? 140 : 116);
            return values;
        }));
    }

    /**
     * Adds videos that only what is read of them tells apart.
     * @param values what that is, for the ones with an even id and for the others
     * @return what is suggested for one with an odd id
     */
    private Set<String> suggestedOnceRead(SavedScreenshots saved, Function<Boolean, byte[]> values) throws IOException {
        Map<String, Long> videos = new LinkedHashMap<>();
        Set<String> even = new HashSet<>();
        // as long as some are missing they count a few at a time, the first ones first
        for (int id = 41; id > 0; id--) {
            String word = id == 41 ? "z" : "x" + "y".repeat(id);
            addVideo(id, word, id == 41 ? new String[0] : id % 2 == 0 ? new String[]{"Even"} : new String[]{"Odd"});
            videos.put(path(word, id), 1L << word.length());
            if (id % 2 == 0) even.add(path(word, id));
        }
        assertEquals("like no other yet", set(), suggested("z", 41));
        saved.take(videos, new SavedScreenshots.Source() {
            @Override
            public byte[] take(String path) {
                return values.apply(even.contains(path));
            }

            @Override
            public String findMissing(String path) {
                return null;
            }
        }, () -> true, 1);
        CategorySuggestions.forget();
        return suggested("z", 41);
    }

    @Test
    public void theReviewTellsHowManyVideosWereReadUntilNearlyAllWere() throws IOException {
        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .putBoolean(VideoProvider.PREFERENCE_CREATE_REMOTE_THUMBS, true).commit();
        Map<String, Long> videos = ScreenshotsJob.readVideos(mContext);
        assertEquals(40, videos.size());
        SavedScreenshots screenshots = new SavedScreenshots(ScreenshotsJob.getFolder(mContext));
        SavedScreenshots sounds = Sounds.saved(ScreenshotsJob.getFolder(mContext));
        String shots = "Screenshots: ";
        String heard = "Sound: ";
        assertEquals(Arrays.asList(shots + "0 of 40", heard + "0 of 40"), readings());
        take(screenshots, videos, 13);
        assertEquals(Arrays.asList(shots + "13 of 40", heard + "0 of 40"), readings());
        take(sounds, videos, 5);
        take(screenshots, videos, 25);
        assertEquals("38 of 40 is nearly all", Arrays.asList(heard + "5 of 40"), readings());
        take(sounds, videos, 33);
        assertEquals(Collections.emptyList(), readings());
    }

    @Test
    public void onlyTheThumbnailsThatAreThereAreWaitedFor() throws IOException {
        PreferenceManager.getDefaultSharedPreferences(mContext).edit()
                .putBoolean(VideoProvider.PREFERENCE_CREATE_REMOTE_THUMBS, true).commit();
        Map<String, Long> videos = ScreenshotsJob.readVideos(mContext);
        Set<String> having = new HashSet<>();
        try (Cursor c = mLibrary.db.rawQuery("SELECT _id, _data FROM files WHERE media_type = 3 ORDER BY _id LIMIT 20", null)) {
            while (c.moveToNext()) {
                mLibrary.addThumbnail(c.getLong(0), true);
                having.add(c.getString(1));
            }
        }
        assertEquals("Thumbnails: 0 of 20 recognized", readings().get(0).split("\\.")[0]);
        videos.keySet().retainAll(having);
        take(PictureModel.saved(ScreenshotsJob.getFolder(mContext)), videos, 20);
        assertTrue(readings().get(0).startsWith("Screenshots: 0 of 40"));
    }

    @Test
    public void videosThatAreNotReadAreNotWaitedFor() {
        // all of them are on the network, and no thumbnail may be made of those
        assertEquals(Collections.emptyList(), readings());
    }

    /** @return the start of what the page tells of them */
    private List<String> readings() {
        List<String> readings = new ArrayList<>();
        for (CategorySuggestions.Progress reading : CategorySuggestions.review(mContext).readings)
            readings.add(mContext.getString(reading.text, reading.done, reading.total).split(" videos")[0]);
        return readings;
    }

    private static void take(SavedScreenshots screenshots, Map<String, Long> videos, int count) throws IOException {
        AtomicInteger left = new AtomicInteger(count);
        screenshots.take(videos, new SavedScreenshots.Source() {
            @Override
            public byte[] take(String path) {
                return new byte[Screenshots.LENGTH];
            }

            @Override
            public String findMissing(String path) {
                return null;
            }
        }, () -> left.getAndDecrement() > 0, 1);
    }

    @Test
    public void theDetailsPageShowsTheSuggestionsUntilTheyAreAdded() {
        addVideo(1, "beach");
        String path = path("beach", 1);
        ChipGroup group = new ChipGroup(new ContextThemeWrapper(mContext, R.style.Theme_MaterialComponents_Bridge));
        AtomicInteger found = new AtomicInteger();
        AtomicInteger added = new AtomicInteger();
        SuggestedCategoryPills pills = new SuggestedCategoryPills(group, found::incrementAndGet, added::incrementAndGet);
        pills.show(path, mTags.getCategories(mContext, path));
        await(() -> found.get() == 1);
        assertEquals(set("+ Trips", "+ Summer"), texts(group));

        // the first one is added, the other one stays without being asked for again
        String first = ((Chip) group.getChildAt(0)).getText().toString();
        group.getChildAt(0).performClick();
        assertEquals(1, added.get());
        assertEquals(Collections.singleton(first.substring(2)), names(mTags.getCategories(mContext, path)));
        pills.show(path, mTags.getCategories(mContext, path));
        assertEquals(1, group.getChildCount());
        assertFalse(texts(group).contains(first));
        assertEquals(1, found.get());

        // another video, not in the library
        pills.show(null, Collections.emptyList());
        assertEquals(0, group.getChildCount());
        assertEquals(View.GONE, group.getVisibility());
    }

    @Test
    public void theCrossOnTheDetailsPageRefusesTheCategoryAndCanBeTakenBack() {
        addVideo(1, "beach");
        String path = path("beach", 1);
        AppCompatActivity page = Robolectric.buildActivity(AppCompatActivity.class).get();
        page.setTheme(R.style.Theme_MaterialComponents_Bridge);
        ChipGroup group = new ChipGroup(page);
        page.setContentView(group);
        AtomicInteger found = new AtomicInteger();
        SuggestedCategoryPills pills = new SuggestedCategoryPills(group, found::incrementAndGet, () -> { });
        pills.show(path, Collections.emptyList());
        await(() -> found.get() == 1);

        Chip first = (Chip) group.getChildAt(0);
        String name = first.getText().toString().substring(2);
        assertEquals("Don't suggest " + name, first.getCloseIconContentDescription().toString());
        first.performCloseIconClick();
        assertEquals(Collections.singletonMap(path, Collections.singleton(id(name))), mTags.getRefused(mContext));
        assertEquals(1, group.getChildCount());
        assertFalse(texts(group).contains("+ " + name));

        await(() -> page.findViewById(com.google.android.material.R.id.snackbar_action) != null);
        page.findViewById(com.google.android.material.R.id.snackbar_action).performClick();
        assertTrue(mTags.getRefused(mContext).isEmpty());
        assertEquals(set("+ Trips", "+ Summer"), texts(group));
    }

    private static Set<String> texts(ChipGroup group) {
        Set<String> texts = new HashSet<>();
        for (int i = 0; i < group.getChildCount(); i++) texts.add(((Chip) group.getChildAt(i)).getText().toString());
        return texts;
    }

    @Test
    public void nothingIsUnderWayOnceDone() {
        suggested("beach", 101);
        assertNull(CategorySuggestions.getProgress());
    }
}
