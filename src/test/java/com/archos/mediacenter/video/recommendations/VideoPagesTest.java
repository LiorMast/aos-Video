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

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.TextView;

import com.archos.mediacenter.video.CustomApplication;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.BrowserByIndexedVideos.BrowserByVideoLibrary;
import com.archos.mediacenter.video.browser.BrowserByIndexedVideos.BrowserWithTagsFilter;
import com.archos.mediacenter.video.browser.adapters.object.Video;

import com.google.android.material.chip.ChipGroup;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static com.archos.mediacenter.video.recommendations.TestLibrary.await;
import static com.archos.mediacenter.video.recommendations.TestLibrary.path;
import static com.archos.mediacenter.video.recommendations.TestLibrary.set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The pages with the filter drawer and the shuffle, over the real databases: the similar videos, the videos
 * suggested for a category, and the ones of a library.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = VideoPagesTest.App.class, qualifiers = "w800dp-h1600dp")
public class VideoPagesTest {

    /** The lists need the class; what the real one starts has no part here. */
    public static class App extends CustomApplication {
        @Override
        public void onCreate() {
            ReflectionHelpers.setStaticField(CustomApplication.class, "mContext", this);
            ReflectionHelpers.setStaticField(CustomApplication.class, "log", LoggerFactory.getLogger(CustomApplication.class));
            ReflectionHelpers.setStaticField(CustomApplication.class, "systemLocale", Locale.getDefault());
        }
    }

    @Rule
    public final TestLibrary mLibrary = new TestLibrary();
    private RankedVideosActivity mActivity;
    private BrowserWithTagsFilter mPage;

    private void show(ActivityController<? extends RankedVideosActivity> controller) {
        mActivity = mLibrary.open(controller);
        mPage = (BrowserWithTagsFilter) mActivity.getSupportFragmentManager().findFragmentById(R.id.root);
        await(() -> list().getAdapter() != null);
    }

    private void showSuggested(String category) {
        show(Robolectric.buildActivity(SuggestedVideosActivity.class,
                new Intent().putExtra("category_id", mLibrary.id(category))));
    }

    private void showSimilar(long id) {
        Video video = Recommendations.readVideos(mLibrary.context, Collections.singletonList(id)).get(0);
        show(Robolectric.buildActivity(RecommendedVideosActivity.class, new Intent().putExtra("VIDEO", video)));
    }

    // in the place of another page, as this one is a part of MainActivity
    private void showLibrary(String location) {
        long library = mLibrary.tags.createLibrary(mLibrary.context, "Mine").id;
        mLibrary.tags.addLocation(mLibrary.context, library, location);
        showSimilar(1);
        mPage = BrowserByVideoLibrary.forLibrary(library);
        mActivity.getSupportFragmentManager().beginTransaction().replace(R.id.root, mPage).commitNow();
    }

    private AbsListView list() {
        View grid = mPage.requireView().findViewById(R.id.archos_grid_view);
        return (AbsListView) (grid.getVisibility() == View.VISIBLE ? grid : mPage.requireView().findViewById(R.id.archos_list_view));
    }

    private List<Long> shown() {
        List<Long> ids = new ArrayList<>();
        if (list().getAdapter() == null) return ids;
        for (int i = 0; i < list().getAdapter().getCount(); i++) ids.add(((Video) list().getAdapter().getItem(i)).getId());
        return ids;
    }

    private void awaitShown(List<Long> ids) {
        try {
            await(() -> shown().equals(ids));
        } catch (AssertionError e) {
            assertEquals(ids, shown());
        }
    }

    private void tap(int position, int button) {
        await(() -> !list().isLayoutRequested() && list().getChildAt(position) != null);
        assertTrue(list().getChildAt(position).findViewById(button).performClick());
    }

    private String message() {
        TextView text = mActivity.findViewById(com.google.android.material.R.id.snackbar_text);
        return text == null ? null : text.getText().toString();
    }

    private void awaitMessage(String text) {
        await(() -> text.equals(message()));
    }

    /** The page looks again some time after the last change. */
    private static void pass(long millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS);
    }

    private static List<Long> without(List<Long> ids, Long... gone) {
        return ids.stream().filter(id -> !Arrays.asList(gone).contains(id)).collect(Collectors.toList());
    }

    private static List<Long> range(long first, long last) {
        return LongStream.rangeClosed(first, last).boxed().collect(Collectors.toList());
    }

    private void addBoats() {
        mLibrary.addVideo(1, "sail", "Boats");
        for (long id = 2; id <= 9; id++) mLibrary.addVideo(id, "sail");
        for (long id = 101; id <= 120; id++) mLibrary.addVideo(id, "tennis", "Sport");
    }

    @Test
    public void theVideosLikeTheOnesOfTheCategoryAreSuggested() {
        addBoats();
        showSuggested("Boats");
        assertEquals(new HashSet<>(range(2, 9)), new HashSet<>(shown()));
        assertEquals("Suggested for Boats", mActivity.getSupportActionBar().getTitle());
    }

    @Test
    public void anApprovedVideoGoesInTheCategoryAndLeavesUntilItIsUndone() {
        addBoats();
        showSuggested("Boats");
        List<Long> before = shown();
        tap(1, R.id.approve);
        awaitShown(without(before, before.get(1)));
        assertEquals(set("Boats"), mLibrary.categories("sail", before.get(1)));
        awaitMessage("1 video added to Boats");
        mActivity.findViewById(com.google.android.material.R.id.snackbar_action).performClick();
        awaitShown(before);
        assertEquals(set(), mLibrary.categories("sail", before.get(1)));
    }

    @Test
    public void aDeniedVideoIsNotSuggestedAgain() {
        addBoats();
        showSuggested("Boats");
        List<Long> before = shown();
        tap(0, R.id.deny);
        awaitShown(without(before, before.get(0)));
        awaitMessage("Boats not suggested again for 1 video");
        assertEquals(set(), mLibrary.categories("sail", before.get(0)));
        assertEquals(set(path("sail", before.get(0))), mLibrary.tags.getRefused(mLibrary.context).keySet());
    }

    @Test
    public void severalVideosAreDecidedAtOnce() {
        addBoats();
        showSuggested("Boats");
        List<Long> before = shown();
        AbsListView list = list();
        await(() -> !list.isLayoutRequested() && list.getChildAt(3) != null);
        assertTrue(mPage.onItemLongClick(list, list.getChildAt(1), 1, before.get(1)));
        assertEquals(1, list.getCheckedItemCount());
        list.performItemClick(list.getChildAt(3), 3, before.get(3));
        assertEquals(2, list.getCheckedItemCount());
        await(() -> !list.isLayoutRequested());
        assertEquals("the bar decides now", View.INVISIBLE, list.getChildAt(0).findViewById(R.id.decision).getVisibility());
        choose(R.string.category_suggested_approve);
        awaitShown(without(before, before.get(1), before.get(3)));
        awaitMessage("2 videos added to Boats");
        assertEquals(set("Boats"), mLibrary.categories("sail", before.get(1)));
        assertEquals(set("Boats"), mLibrary.categories("sail", before.get(3)));
        await(() -> !list().isLayoutRequested() && list().getChildAt(0).findViewById(R.id.decision).getVisibility() == View.VISIBLE);
        assertEquals(0, list().getCheckedItemCount());
    }

    // the action of the bar of the selection
    private void choose(int action) {
        ViewGroup bar = mActivity.findViewById(androidx.appcompat.R.id.action_context_bar);
        await(() -> bar.findViewById(action) != null);
        assertTrue(bar.findViewById(action).performClick());
    }

    @Test
    public void whatIsFoundAfterAChangeComesAtTheEnd() {
        addBoats();
        showSuggested("Boats");
        List<Long> before = shown();
        for (long id = 10; id <= 12; id++) mLibrary.addVideo(id, "sail");
        tap(0, R.id.approve);
        List<Long> left = without(before, before.get(0));
        awaitShown(left);
        pass(2000);
        await(() -> shown().size() == left.size() + 3);
        assertEquals("the others stay where they were", left, shown().subList(0, left.size()));
        assertEquals(new HashSet<>(range(10, 12)), new HashSet<>(shown().subList(left.size(), left.size() + 3)));
    }

    @Test
    public void thePageIsEmptyOnceAllAreDecided() {
        mLibrary.addVideo(1, "sail", "Boats");
        mLibrary.addVideo(2, "sail");
        showSuggested("Boats");
        assertEquals(range(2, 2), shown());
        tap(0, R.id.deny);
        awaitEmpty(R.string.category_suggested_none);
    }

    private void awaitEmpty(int message) {
        await(() -> {
            TextView text = mPage.requireView().findViewById(R.id.empty_view_text);
            return text != null && text.isShown() && text.getText().toString().equals(mActivity.getString(message));
        });
    }

    @Test
    public void theFilterLooksForSimilarVideosInTheWholeLibrary() {
        for (long id = 1; id <= 250; id++) mLibrary.addVideo(id, "sail", "Sea");
        for (long id = 1; id <= 250; id += 50) mLibrary.tags.addToCategory(mLibrary.context, path("sail", id), "Boats");
        showSimilar(2);
        List<Long> all = shown();
        assertEquals(200, all.size());
        assertFalse(all.contains(2L));
        assertEquals("Similar videos", mActivity.getSupportActionBar().getTitle());
        assertEquals("Video 2", mActivity.getSupportActionBar().getSubtitle());

        tapCategory("Boats");
        await(() -> shown().size() == 5);
        assertEquals("the whole library is searched", set(1L, 51L, 101L, 151L, 201L), new HashSet<>(shown()));
        assertEquals("Boats", mActivity.getSupportActionBar().getSubtitle());
    }

    private void tapCategory(String name) {
        ChipGroup pills = mPage.requireView().findViewById(R.id.filter_chips);
        for (int i = 0; i < pills.getChildCount(); i++) {
            if (!((TextView) pills.getChildAt(i)).getText().toString().equals(name)) continue;
            pills.getChildAt(i).performClick();
            return;
        }
        throw new AssertionError("no pill " + name);
    }

    @Test
    public void theSimilarVideosAreShuffledAndSelected() {
        for (long id = 1; id <= 40; id++) mLibrary.addVideo(id, "sail");
        showSimilar(1);
        List<Long> before = shown();
        chooseInMenu(R.string.shuffle_videos);
        await(() -> !shown().equals(before));
        assertEquals(new HashSet<>(before), new HashSet<>(shown()));
        assertTrue(mPage.onItemLongClick(list(), list().getChildAt(1), 1, shown().get(1)));
        assertEquals(1, list().getCheckedItemCount());
    }

    @Test
    public void theBestOnesComeFirstUntilAnotherOrderIsChosen() {
        for (long id = 1; id <= 9; id++) mLibrary.addVideo(id, "sail");
        showSimilar(1);
        List<Long> best = shown();
        sort(0x1011); // by name, descending
        awaitShown(Arrays.asList(9L, 8L, 7L, 6L, 5L, 4L, 3L, 2L));
        sort(0x10A0); // the order of the page
        awaitShown(best);
    }

    // as the item of the sort menu with that id
    private void sort(int item) {
        mPage.onSubmenuItemSelected(ReflectionHelpers.getField(mPage, "mSortModeSubmenu"), 0, item);
    }

    @Test
    public void aLibraryIsFilteredShuffledAndSelected() {
        for (long id = 1; id <= 20; id++) mLibrary.addVideo(id, "sail", id <= 5 ? "Boats" : "Sea");
        showLibrary("smb://nas/videos");
        assertEquals("Mine", mActivity.getSupportActionBar().getTitle());
        await(() -> shown().size() == 20);
        for (int i = 0; i < 2; i++) { // the message has to come back too
            tapCategory("Boats");
            await(() -> shown().size() == 5);
            assertEquals(new HashSet<>(range(1, 5)), new HashSet<>(shown()));
            tapCategory("Sea");
            awaitEmpty(R.string.video_library_no_filter_match);
            tapCategory("Boats");
            await(() -> shown().size() == 15);
            tapCategory("Sea");
            await(() -> shown().size() == 20);
        }
        List<Long> before = shown();
        chooseInMenu(R.string.shuffle_videos);
        await(() -> !shown().equals(before));
        assertEquals(new HashSet<>(before), new HashSet<>(shown()));
        assertTrue(mPage.onItemLongClick(list(), list().getChildAt(1), 1, shown().get(1)));
        assertEquals(1, list().getCheckedItemCount());
    }

    @Test
    public void aLibraryOnlyHasTheVideosOfItsLocations() {
        for (long id = 1; id <= 9; id++) mLibrary.addVideo(id, "sail");
        showLibrary("smb://nas/other");
        awaitEmpty(R.string.video_library_empty);
    }

    private void chooseInMenu(int item) {
        mActivity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, Shadows.shadowOf(mActivity).getOptionsMenu().findItem(item));
    }
}
