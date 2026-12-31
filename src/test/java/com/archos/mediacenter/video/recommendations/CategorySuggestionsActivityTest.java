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
import android.app.Dialog;
import android.view.View;
import android.widget.CheckBox;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediaprovider.video.VideoProvider;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.tabs.TabLayout;
import com.squareup.picasso.Picasso;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.archos.mediacenter.video.recommendations.TestLibrary.await;
import static com.archos.mediacenter.video.recommendations.TestLibrary.set;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class, qualifiers = "w800dp-h1600dp")
public class CategorySuggestionsActivityTest {

    @Rule
    public final TestLibrary mLibrary = new TestLibrary();
    private static boolean sPictures;
    private CategorySuggestionsActivity mPage;

    @Before
    public void setUp() {
        // what the app gets from Picasso's own provider, once per process
        if (!sPictures) Picasso.setSingletonInstance(new Picasso.Builder(mLibrary.context).build());
        sPictures = true;
        for (int i = 0; i < 20; i++) {
            mLibrary.addVideo(100 + i, "beach", "Trips");
            mLibrary.addVideo(200 + i, "tennis", "Sport");
        }
        // to review: 6 and 5 without categories, then one like no other; 5 with one that miss another
        for (int i = 1; i <= 6; i++) mLibrary.addVideo(i, "beach");
        for (int i = 11; i <= 15; i++) mLibrary.addVideo(i, "tennis");
        mLibrary.addVideo(21, "xyz");
        for (int i = 331; i <= 335; i++) mLibrary.addVideo(i, "tennis", "Club");
    }

    private void open() {
        mPage = mLibrary.open(Robolectric.buildActivity(CategorySuggestionsActivity.class));
        awaitGroups();
    }

    private void awaitGroups() {
        await(() -> mPage.findViewById(R.id.progress).getVisibility() == View.GONE);
    }

    private List<String> tabs() {
        TabLayout tabs = mPage.findViewById(R.id.tabs);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) texts.add(tabs.getTabAt(i).getText().toString());
        return texts;
    }

    private void selectTab(int tab) {
        TabLayout tabs = mPage.findViewById(R.id.tabs);
        tabs.selectTab(tabs.getTabAt(tab));
        awaitGroups();
    }

    private RecyclerView groups() {
        return mPage.findViewById(R.id.suggestion_groups);
    }

    private View group(int position) {
        await(() -> !groups().isLayoutRequested() && groups().findViewHolderForAdapterPosition(position) != null);
        return groups().findViewHolderForAdapterPosition(position).itemView;
    }

    private String title(int group) {
        return ((CheckBox) group(group).findViewById(R.id.title)).getText().toString();
    }

    private List<Chip> pills(int group) {
        ChipGroup pills = group(group).findViewById(R.id.pills);
        List<Chip> all = new ArrayList<>();
        for (int i = 0; i < pills.getChildCount(); i++) all.add((Chip) pills.getChildAt(i));
        return all;
    }

    private void tap(int group, String pill) {
        for (Chip chip : pills(group)) {
            if (!chip.getText().toString().equals(pill)) continue;
            assertTrue(pill, chip.isEnabled());
            chip.performClick();
            return;
        }
        throw new AssertionError("no pill " + pill);
    }

    private void refuse(int group, String pill) {
        for (Chip chip : pills(group)) {
            if (!chip.getText().toString().equals(pill)) continue;
            chip.performCloseIconClick();
            return;
        }
        throw new AssertionError("no pill " + pill);
    }

    private List<String> texts(int group) {
        return pills(group).stream().map(pill -> pill.getText().toString()).collect(Collectors.toList());
    }

    // the message about what was done, which takes the place of the last one
    private void undo(String message) {
        await(() -> {
            TextView text = mPage.findViewById(com.google.android.material.R.id.snackbar_text);
            return text != null && text.getText().toString().equals(message);
        });
        mPage.findViewById(com.google.android.material.R.id.snackbar_action).performClick();
        // a test that ends while it moves away stops the animations of the next ones
        await(() -> mPage.findViewById(com.google.android.material.R.id.snackbar_text) == null);
    }

    private void awaitCategories(String word, long id, String... categories) {
        await(() -> mLibrary.categories(word, id).equals(set(categories)));
    }

    @Test
    public void theTwoListsShowTheirGroups() {
        open();
        assertEquals(Arrays.asList("Without categories (11)", "With categories (5)"), tabs());
        assertEquals(3, groups().getAdapter().getItemCount());
        assertEquals("6 videos, 6 ticked", title(0));
        assertEquals("+ Trips", pills(0).get(0).getText().toString());
        assertEquals("1 video without a suggestion, 0 ticked", title(2));
        assertFalse("nothing is ticked", pills(2).get(0).isEnabled());
        selectTab(1);
        assertEquals(1, groups().getAdapter().getItemCount());
        assertEquals("+ Sport", pills(0).get(0).getText().toString());
    }

    @Test
    public void aTapGivesTheCategoryToTheTickedVideosAndCanBeTakenBack() {
        open();
        // the first video is left out
        RecyclerView videos = group(0).findViewById(R.id.videos);
        long left = ((TickedVideosAdapter) videos.getAdapter()).get(0).getId();
        videos.findViewHolderForAdapterPosition(0).itemView.performClick();
        assertEquals("6 videos, 5 ticked", title(0));
        tap(0, "+ Trips");
        for (int i = 1; i <= 6; i++) awaitCategories("beach", i, i == left ? new String[0] : new String[]{"Trips"});
        assertEquals("1 video, 0 ticked", title(0));
        assertEquals("Without categories (6)", tabs().get(0));

        undo("5 videos added to Trips");
        for (int i = 1; i <= 6; i++) awaitCategories("beach", i);
        assertEquals("6 videos, 5 ticked", title(0));
        assertTrue(mLibrary.tags.getRefused(mLibrary.context).isEmpty());
    }

    // 5 videos to review that may miss Live, Music and Stage
    private void openWithThreeSuggestions() {
        for (int i = 0; i < 20; i++) mLibrary.addVideo(400 + i, "opera", "Live", "Music", "Stage");
        for (int i = 41; i <= 45; i++) mLibrary.addVideo(i, "opera", "Club");
        open();
        selectTab(1);
    }

    // the group with these suggestions, all of its videos ticked
    private int groupWith(String... pills) {
        for (int group = 0; group < groups().getAdapter().getItemCount(); group++) {
            if (!new HashSet<>(texts(group)).equals(set(pills))) continue;
            if (!((CheckBox) group(group).findViewById(R.id.title)).isChecked()) group(group).findViewById(R.id.title).performClick();
            return group;
        }
        throw new AssertionError("no group with " + Arrays.toString(pills));
    }

    @Test
    public void afterAnApprovalTheOtherSuggestionsAreStillThere() {
        openWithThreeSuggestions();
        int group = groupWith("+ Live", "+ Music", "+ Stage", "Other…", "Not these");
        tap(group, "+ Music");
        for (int i = 41; i <= 45; i++) awaitCategories("opera", i, "Club", "Music");
        assertEquals("they stay for the other suggestions", "5 videos, 5 ticked", title(group));
        assertEquals(set("+ Live", "+ Stage", "Other…", "Not these"), new HashSet<>(texts(group)));

        undo("5 videos added to Music");
        for (int i = 41; i <= 45; i++) awaitCategories("opera", i, "Club");
        assertEquals(set("+ Live", "+ Music", "+ Stage", "Other…", "Not these"), new HashSet<>(texts(group)));

        tap(group, "+ Music");
        refuse(group, "+ Live");
        assertEquals(Arrays.asList("+ Stage", "Other…", "Not these"), texts(group));
        tap(group, "+ Stage");
        for (int i = 41; i <= 45; i++) awaitCategories("opera", i, "Club", "Music", "Stage");
        assertEquals(5, mLibrary.tags.getRefused(mLibrary.context).size());
        assertEquals("nothing is left to choose for them", 1, groups().getAdapter().getItemCount());
    }

    @Test
    public void whatAnApprovalGivesThroughALinkIsNotSuggestedAnyMore() {
        openWithThreeSuggestions();
        mLibrary.tags.link(mLibrary.context, mLibrary.id("Music"), mLibrary.id("Stage"), false);
        selectTab(0);
        open();
        selectTab(1);
        int group = groupWith("+ Live", "+ Music", "+ Stage", "Other…", "Not these");
        tap(group, "+ Music");
        for (int i = 41; i <= 45; i++) awaitCategories("opera", i, "Club", "Music", "Stage");
        assertEquals(Arrays.asList("+ Live", "Other…", "Not these"), texts(group));
    }

    @Test
    public void afterChoosingOtherCategoriesTheSuggestionsLeftAreStillThere() {
        openWithThreeSuggestions();
        int group = groupWith("+ Live", "+ Music", "+ Stage", "Other…", "Not these");
        tap(group, "Other…");
        await(() -> ShadowDialog.getLatestDialog() != null && ShadowDialog.getLatestDialog().isShowing());
        Dialog dialog = ShadowDialog.getLatestDialog();
        ChipGroup pills = dialog.findViewById(R.id.dialog_category_chips);
        for (int i = 0; i < pills.getChildCount(); i++)
            if (((Chip) pills.getChildAt(i)).getText().toString().equals("Stage")) pills.getChildAt(i).performClick();
        for (int i = 41; i <= 45; i++) awaitCategories("opera", i, "Club", "Stage");
        dialog.dismiss();
        await(() -> !texts(group).contains("+ Stage"));
        assertEquals("5 videos, 5 ticked", title(group));
        assertEquals(set("+ Live", "+ Music", "Other…", "Not these"), new HashSet<>(texts(group)));
    }

    @Test
    public void theTitleTicksAllOrNone() {
        open();
        group(0).findViewById(R.id.title).performClick();
        assertEquals("6 videos, 0 ticked", title(0));
        for (Chip pill : pills(0)) assertFalse(pill.isEnabled());
        group(0).findViewById(R.id.title).performClick();
        assertEquals("6 videos, 6 ticked", title(0));
    }

    @Test
    public void whatIsRefusedIsNotSuggestedAgain() {
        open();
        tap(0, "Not these");
        await(() -> mLibrary.tags.getRefused(mLibrary.context).size() == 6);
        assertEquals("5 videos, 5 ticked", title(0));
        // another list: everything is worked out again
        selectTab(1);
        selectTab(0);
        assertEquals("5 videos, 5 ticked", title(0));
        assertEquals("6 videos without a suggestion, 0 ticked", title(1));
        assertEquals("1 video without a suggestion, 0 ticked", title(2));
    }

    @Test
    public void theCrossRefusesOneCategoryForTheTickedVideosOnly() {
        for (int i = 0; i < 20; i++) mLibrary.addVideo(400 + i, "opera", "Music", "Stage");
        for (int i = 41; i <= 45; i++) mLibrary.addVideo(i, "opera", "Club");
        open();
        selectTab(1);
        int group = texts(0).contains("+ Music") ? 0 : 1;
        assertEquals(set("+ Music", "+ Stage", "Other…", "Not these"), new HashSet<>(texts(group)));
        if (!title(group).equals("5 videos, 5 ticked")) group(group).findViewById(R.id.title).performClick();
        RecyclerView videos = group(group).findViewById(R.id.videos);
        long left = ((TickedVideosAdapter) videos.getAdapter()).get(0).getId();
        videos.findViewHolderForAdapterPosition(0).itemView.performClick();
        assertEquals("5 videos, 4 ticked", title(group));

        refuse(group, "+ Music");
        await(() -> mLibrary.tags.getRefused(mLibrary.context).size() == 4);
        for (Map.Entry<String, Set<Long>> video : mLibrary.tags.getRefused(mLibrary.context).entrySet()) {
            assertEquals(Collections.singleton(mLibrary.id("Music")), video.getValue());
            assertFalse(video.getKey().equals(TestLibrary.path("opera", left)));
        }
        assertEquals("they stay for the other suggestion", "4 videos, 4 ticked", title(group));
        assertEquals(Arrays.asList("+ Stage", "Other…", "Not these"), texts(group));
        assertEquals("the other one stays as it was", "1 video, 0 ticked", title(group + 1));
        assertTrue(texts(group + 1).contains("+ Music"));
        refuse(group + 1, "+ Music");
        assertEquals("nothing is ticked there", "1 video, 0 ticked", title(group + 1));

        undo("Music not suggested again for 4 videos");
        await(() -> mLibrary.tags.getRefused(mLibrary.context).isEmpty());
        assertEquals("5 videos, 4 ticked", title(group));
        assertTrue(texts(group).contains("+ Music"));
        assertEquals(2, groups().getAdapter().getItemCount());
    }

    @Test
    public void videosWithNoSuggestionLeftLeave() {
        open();
        refuse(0, "+ Trips");
        await(() -> mLibrary.tags.getRefused(mLibrary.context).size() == 6);
        assertEquals("5 videos, 5 ticked", title(0));
        assertEquals("Without categories (5)", tabs().get(0));
        undo("Trips not suggested again for 6 videos");
        assertEquals("6 videos, 6 ticked", title(0));
    }

    private String groupSize() {
        return ((TextView) mPage.findViewById(R.id.group_size_text)).getText().toString();
    }

    @Test
    public void theSizeOfTheGroupsIsChosenOnThePageAndRemembered() {
        open();
        assertEquals("Videos in a group: 10", groupSize());
        SeekBar size = mPage.findViewById(R.id.group_size);
        assertEquals("2 to 50", 48, size.getMax());
        SeekBar.OnSeekBarChangeListener slide = Shadows.shadowOf(size).getOnSeekBarChangeListener();
        size.setPressed(true);
        size.setProgress(0);
        slide.onProgressChanged(size, 0, true);
        assertEquals("Videos in a group: 2", groupSize());
        assertEquals("not before it is let go", 3, groups().getAdapter().getItemCount());
        slide.onStopTrackingTouch(size);
        awaitGroups();
        assertEquals("of 6, 5 and 1 videos", 7, groups().getAdapter().getItemCount());
        open();
        assertEquals("Videos in a group: 2", groupSize());
        assertEquals(0, ((SeekBar) mPage.findViewById(R.id.group_size)).getProgress());
        assertEquals(7, groups().getAdapter().getItemCount());
    }

    @Test
    public void thePageTellsHowManyVideosWereRead() {
        open();
        assertEquals("none is", View.GONE, mPage.findViewById(R.id.readings).getVisibility());
        PreferenceManager.getDefaultSharedPreferences(mLibrary.context).edit()
                .putBoolean(VideoProvider.PREFERENCE_CREATE_REMOTE_THUMBS, true).commit();
        open();
        TextView text = mPage.findViewById(R.id.readings);
        assertEquals(View.VISIBLE, text.getVisibility());
        String[] lines = text.getText().toString().split("\n");
        assertEquals(2, lines.length);
        assertTrue(lines[0], lines[0].startsWith("Screenshots: 0 of 57 videos"));
        assertTrue(lines[1], lines[1].startsWith("Sound: 0 of 57 videos"));
    }

    @Test
    public void theSwitchAddsTheSureOnesWhichCanBeKeptOrRemoved() {
        open();
        ((SwitchCompat) mPage.findViewById(R.id.automatic)).performClick();
        awaitGroups();
        assertTrue(CategorySuggestions.isAutomatic(mPage));
        assertEquals(Arrays.asList("Without categories (0)", "With categories (5)", "Review added (11)"), tabs());
        assertEquals(set("Club"), mLibrary.categories("tennis", 331));
        selectTab(2);
        assertEquals("Trips · 6 videos, 6 ticked", title(0));
        tap(0, "Keep");
        await(() -> mLibrary.tags.getAutomatic(mLibrary.context).size() == 5);
        tap(0, "Remove");
        awaitCategories("tennis", 11);
        assertEquals(set("Trips"), mLibrary.categories("beach", 1));
        assertEquals(0, groups().getAdapter().getItemCount());
        undo("Taken off 5 videos");
        awaitCategories("tennis", 11, "Sport");
        assertEquals("the kept ones are not back", 1, groups().getAdapter().getItemCount());
        assertEquals("Sport · 5 videos, 5 ticked", title(0));
        assertEquals(5, mLibrary.tags.getAutomatic(mLibrary.context).size());
    }
}
