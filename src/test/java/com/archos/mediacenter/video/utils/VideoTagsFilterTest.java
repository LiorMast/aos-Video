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

package com.archos.mediacenter.video.utils;

import android.content.Context;
import android.os.Bundle;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The filter of the library and folder pages' drawer: its state, what it keeps and its summary. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class VideoTagsFilterTest {

    private static final String A = "smb://nas/courses/a.mkv";
    private static final String B = "smb://nas/courses/b.mkv";
    private static final String C = "/storage/emulated/0/Movies/c.mp4";
    private static final String D = "/storage/emulated/0/Movies/d.mp4";

    private Context mContext;
    private final VideoTagsDb mDb = VideoTagsDb.INSTANCE;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mDb.close();
        mContext.deleteDatabase(VideoTagsDb.DATABASE_NAME);
    }

    @After
    public void tearDown() {
        mDb.close();
    }

    private long id(String name) {
        for (VideoTagsDb.Category category : mDb.getAllCategories(mContext))
            if (category.name.equals(name)) return category.id;
        throw new AssertionError("no category " + name);
    }

    @Test
    public void choosingCategoriesAndUncategorizedExcludeEachOther() {
        VideoTagsFilter filter = new VideoTagsFilter();
        assertFalse(filter.isActive());
        filter.setLikedOnly(true);
        assertTrue(filter.isActive());
        assertFalse("the likes alone need no file name rule", filter.usesCategories());

        filter.toggleCategory(1L);
        filter.toggleCategory(2L);
        assertEquals(Arrays.asList(1L, 2L), filter.getCategoryIds());
        assertTrue(filter.usesCategories());
        filter.setUncategorized(true);
        assertTrue("the uncategorized videos leave the categories", filter.getCategoryIds().isEmpty());
        filter.toggleCategory(3L);
        assertFalse("a category leaves the uncategorized videos", filter.isUncategorized());
        filter.toggleCategory(3L);
        assertTrue(filter.getCategoryIds().isEmpty());

        filter.clear();
        assertFalse(filter.isActive());
    }

    @Test
    public void theFilterGoesThroughABundle() {
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.setLikedOnly(true);
        filter.toggleCategory(7L);
        filter.toggleCategory(3L);
        Bundle bundle = new Bundle();
        filter.toBundle(bundle);

        VideoTagsFilter copy = VideoTagsFilter.fromBundle(bundle);
        assertTrue(copy.isLikedOnly());
        assertFalse(copy.isUncategorized());
        assertEquals("in the order they were chosen", Arrays.asList(7L, 3L), copy.getCategoryIds());
        assertFalse("no bundle: no filter", VideoTagsFilter.fromBundle(null).isActive());
        assertFalse(VideoTagsFilter.fromBundle(new Bundle()).isActive());
        assertEquals(Collections.singletonList(5L), VideoTagsFilter.forCategory(5L).getCategoryIds());

        // a copy is a filter of its own
        VideoTagsFilter other = new VideoTagsFilter(copy);
        other.clear();
        assertTrue(copy.isActive());
    }

    @Test
    public void deletedCategoriesLeaveTheFilter() {
        mDb.addToCategory(mContext, A, "Git");
        mDb.addToCategory(mContext, B, "AWS");
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.toggleCategory(id("Git"));
        filter.toggleCategory(id("AWS"));
        assertFalse(filter.retainExisting(mContext));

        mDb.deleteCategory(mContext, id("Git"));
        assertTrue(filter.retainExisting(mContext));
        assertEquals(Collections.singletonList(id("AWS")), filter.getCategoryIds());
    }

    @Test
    public void theSummaryNamesWhatTheFilterKeeps() {
        mDb.addToCategory(mContext, A, "trampling");
        mDb.addToCategory(mContext, B, "toilet");
        VideoTagsFilter filter = new VideoTagsFilter();
        assertNull("no filter, no subtitle", filter.summary(mContext));

        filter.toggleCategory(id("toilet"));
        filter.toggleCategory(id("trampling"));
        assertEquals("in the order they were chosen", "toilet + trampling", filter.summary(mContext));
        filter.setLikedOnly(true);
        assertEquals("Liked only · toilet + trampling", filter.summary(mContext));
        filter.setUncategorized(true);
        assertEquals("Liked only · Uncategorized videos", filter.summary(mContext));
    }

    @Test
    public void theMatcherKeepsTheVideosInEveryChosenCategory() {
        mDb.addToCategory(mContext, A, "Claude");
        mDb.addToCategory(mContext, B, "Claude");
        mDb.addToCategory(mContext, B, "AWS");
        mDb.addToCategory(mContext, C, "AWS");
        mDb.setLiked(mContext, A, true);
        mDb.setLiked(mContext, C, true);
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.toggleCategory(id("Claude"));
        filter.toggleCategory(id("AWS"));

        VideoTagsFilter.Matcher both = filter.matcher(mContext);
        assertTrue(both.matches(B, true));
        assertFalse(both.matches(A, true));
        assertFalse(both.matches(C, true));
        assertFalse("a file the media library doesn't have has no category", both.matches(B, false));
        assertFalse(both.matches(null, true));

        filter.toggleCategory(id("AWS"));
        filter.setLikedOnly(true);
        VideoTagsFilter.Matcher likedClaude = filter.matcher(mContext);
        assertTrue(likedClaude.matches(A, true));
        assertFalse("in Claude but not liked", likedClaude.matches(B, true));

        VideoTagsFilter likedOnly = new VideoTagsFilter();
        likedOnly.setLikedOnly(true);
        VideoTagsFilter.Matcher liked = likedOnly.matcher(mContext);
        assertTrue(liked.matches(A, true));
        assertTrue(liked.matches(C, true));
        assertFalse(liked.matches(B, true));
        assertFalse(liked.matches(D, true));
    }

    @Test
    public void theMatcherOfTheUncategorizedVideosLeavesOutTheCategorizedOnes() {
        mDb.addToCategory(mContext, A, "Claude");
        mDb.setLiked(mContext, A, true);
        mDb.setLiked(mContext, C, true);
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.setUncategorized(true);

        VideoTagsFilter.Matcher uncategorized = filter.matcher(mContext);
        assertFalse(uncategorized.matches(A, true));
        assertTrue(uncategorized.matches(C, true));
        assertTrue(uncategorized.matches(D, true));
        assertFalse("only library videos can be given a category", uncategorized.matches(D, false));

        filter.setLikedOnly(true);
        VideoTagsFilter.Matcher likedUncategorized = filter.matcher(mContext);
        assertTrue(likedUncategorized.matches(C, true));
        assertFalse("not liked", likedUncategorized.matches(D, true));
        assertFalse("in a category", likedUncategorized.matches(A, true));
    }

    @Test
    public void theLibrarySelectionMatchesNothingWithoutVideos() {
        // no media library here: no path has a library id
        VideoTagsFilter filter = VideoTagsFilter.forCategory(12345L);
        assertEquals("_id IN (-1)", filter.librarySelection(mContext));
        filter.setUncategorized(true);
        filter.setLikedOnly(true);
        assertEquals("_id NOT IN (-1) AND _id IN (-1)", filter.librarySelection(mContext));
    }

    private static long seconds(int year, int month, int day, ZoneId zone) {
        return LocalDate.of(year, month, day).atStartOfDay(zone).toEpochSecond();
    }

    @Test
    public void theDatesAddedIncludeTheFirstAndTheLastDay() {
        ZoneId paris = ZoneId.of("Europe/Paris");
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.setAdded(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 24));
        assertTrue(filter.isActive());
        assertFalse("the dates need no file name rule", filter.usesCategories());
        // up to the first second of the 25th, left out
        assertEquals("date_added >= " + seconds(2026, 12, 1, paris) + " AND date_added < " + seconds(2026, 12, 25, paris),
                filter.addedSelection(paris));

        // the clocks go forward on 2026-03-29 in Paris: that day has 23 hours
        filter.setAdded(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 3, 29));
        long start = seconds(2026, 3, 29, paris);
        assertEquals("date_added >= " + start + " AND date_added < " + (start + 23 * 3600), filter.addedSelection(paris));
    }

    @Test
    public void theDatesAddedCombineWithTheRest() {
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.setAdded(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 24));
        String added = filter.addedSelection(ZoneId.systemDefault());
        assertEquals("the dates alone don't ask for likes or categories", added, filter.librarySelection(mContext));
        filter.setLikedOnly(true);
        assertEquals(added + " AND _id IN (-1)", filter.librarySelection(mContext));
        filter.setLikedOnly(false);
        filter.toggleCategory(12345L);
        assertEquals(added + " AND _id IN (-1)", filter.librarySelection(mContext));
        filter.setUncategorized(true);
        assertEquals(added + " AND _id NOT IN (-1)", filter.librarySelection(mContext));
        assertEquals("choosing something else keeps the dates", LocalDate.of(2026, 12, 1), filter.getAddedFirst());

        filter.clear();
        assertFalse(filter.isActive());
        assertNull(filter.getAddedFirst());
        assertNull(filter.getAddedLast());
    }

    @Test
    public void theDatesAddedGoThroughABundleAndACopy() {
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.setAdded(LocalDate.of(1969, 12, 30), LocalDate.of(2026, 12, 24));
        Bundle bundle = new Bundle();
        filter.toBundle(bundle);
        VideoTagsFilter copy = new VideoTagsFilter(VideoTagsFilter.fromBundle(bundle));
        assertEquals(LocalDate.of(1969, 12, 30), copy.getAddedFirst());
        assertEquals(LocalDate.of(2026, 12, 24), copy.getAddedLast());

        // turned off, they leave a bundle that had them
        filter.setAdded(null, null);
        filter.toBundle(bundle);
        assertFalse(VideoTagsFilter.fromBundle(bundle).isActive());
    }

    @Test
    public void theSummaryHasTheDatesAdded() {
        VideoTagsFilter filter = new VideoTagsFilter();
        filter.setAdded(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 24));
        assertNull("no dates, no label", new VideoTagsFilter().addedLabel(mContext));
        String label = filter.addedLabel(mContext);
        assertTrue(label, label.contains("1") && label.contains("24") && label.contains("2026"));
        assertEquals("Added " + label, filter.summary(mContext));
        filter.setLikedOnly(true);
        assertEquals("Added " + label + " · Liked only", filter.summary(mContext));
    }
}
