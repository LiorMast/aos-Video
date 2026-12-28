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
import android.graphics.Bitmap;
import android.view.ContextThemeWrapper;
import android.view.View;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.VideoTagsDb;
import com.archos.mediaprovider.video.VideoOpenHelper;
import com.archos.mediaprovider.video.VideoStore;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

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
            addThumbnail(id, id % 2 == 0);
        }
        addVideo(50, "z");
        addThumbnail(50, true);
        assertEquals(set("Even"), suggested("z", 50));
    }

    private void addThumbnail(long id, boolean even) throws IOException {
        File file = new File(mContext.getCacheDir(), id + ".jpg");
        int[] pixels = new int[128 * 72];
        for (int i = 0; i < pixels.length; i++)
            pixels[i] = (even ? i % 128 : i / 128) / 16 % 2 == 0 ? 0xff000000 : 0xffffffff;
        try (FileOutputStream out = new FileOutputStream(file)) {
            Bitmap.createBitmap(pixels, 128, 72, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, out);
        }
        ContentValues values = new ContentValues();
        values.put(VideoStore.Video.Thumbnails.VIDEO_ID, id);
        values.put(VideoStore.Video.Thumbnails.DATA, file.getPath());
        mLibrary.db.insertOrThrow(VideoOpenHelper.VIDEOTHUMBNAIL_TABLE_NAME, null, values);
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
