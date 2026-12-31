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

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.recommendations.SuggestedVideosActivity;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Category settings: the categories with their number of videos, their links and their strings;
 * renaming them, linking them, attaching strings (plain or regular expressions, giving the category
 * or keeping it off) to them and deleting them. Started with forCategory, only the dialog of one category
 * (VideoCategoryDialogActivity, e.g. from a long press on a pill of the filter drawer).
 */
public class VideoCategoriesActivity extends AppCompatActivity {

    // a one-way link and a two-way one, before the name of the linked category
    private static final String ONE_WAY = "→ ";
    private static final String TWO_WAY = "⇄ ";

    // opens only the dialog of that category, over the page underneath (VideoCategoryDialogActivity)
    private static final String EXTRA_CATEGORY_ID = "category_id";

    private RecyclerView mList;
    private TextView mEmpty;
    private EditText mSearch;
    private final CategoriesAdapter mAdapter = new CategoriesAdapter();
    // every category with its counts, strings and links, of which the list shows the ones the search matches
    private final List<VideoTagsDb.Category> mCategories = new ArrayList<>();
    private Map<Long, Integer> mCounts = new HashMap<>();
    private Map<Long, List<VideoTagsDb.CategoryString>> mStrings = new HashMap<>();
    private Map<Long, Set<Long>> mLinks = new HashMap<>();
    // the dialog of a category, and one opened from it (renaming, linking)
    private AlertDialog mDialog;
    private AlertDialog mSubDialog;
    // changes the strings and links one after the other, off the main thread (they go through the library)
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();

    // one-category mode: the id of the category whose dialog is shown alone, else -1
    private long mSingleId = -1;
    private boolean mSingleShown;

    /**
     * @return the intent showing only the settings dialog of that category, over the page that starts it;
     * closing the dialog goes back to that page
     */
    public static Intent forCategory(Context context, long categoryId) {
        return new Intent(context, VideoCategoryDialogActivity.class).putExtra(EXTRA_CATEGORY_ID, categoryId);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.video_categories_activity);
        MiscUtils.applySystemWindowInsets(findViewById(R.id.root), true, (v, left, top, right, bottom) ->
                v.setPadding(left, top, right, bottom));
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setHomeButtonEnabled(true);
        }
        mEmpty = findViewById(R.id.empty_textview);
        mList = findViewById(R.id.recycler_view);
        mList.setLayoutManager(new LinearLayoutManager(this));
        mList.setAdapter(mAdapter);
        mSearch = findViewById(R.id.category_search);
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                showCategories();
            }
        });
        // the list already follows the text: the search key only puts the keyboard away
        mSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        // the keyboard only comes when the search field is tapped
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        mSingleId = getIntent().getLongExtra(EXTRA_CATEGORY_ID, -1);
        // the list stays hidden: only the dialog shows, over the page underneath
        if (mSingleId >= 0) findViewById(R.id.root).setVisibility(View.GONE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        if (mSingleId >= 0 && !mSingleShown) {
            mSingleShown = true;
            VideoTagsDb.Category category = find(mSingleId);
            if (category == null) finish();
            else showCategory(category);
        }
    }

    /**
     * In one-category mode, finishes once none of its dialogs is left (the dialogs are dismissed on onStop
     * too, so that no invisible activity stays). Checked after the dismissal: deleting replaces the
     * category's dialog with the confirmation, which must keep the activity.
     */
    private void finishIfDone() {
        // a rotation dismisses them too, but the new activity (same token) shows the dialog again
        if (mSingleId < 0 || isChangingConfigurations()) return;
        getWindow().getDecorView().post(() -> {
            if (mDialog == null && mSubDialog == null && !isFinishing() && !isDestroyed()) finish();
        });
    }

    @Override
    protected void onStop() {
        if (mSubDialog != null) {
            mSubDialog.dismiss();
            mSubDialog = null;
        }
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        mWorker.shutdown();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void refresh() {
        mCategories.clear();
        mCategories.addAll(VideoTagsDb.INSTANCE.getAllCategories(this));
        mCounts = VideoTagsDb.INSTANCE.getVideoCounts(this);
        mStrings = VideoTagsDb.INSTANCE.getStrings(this);
        mLinks = VideoTagsDb.INSTANCE.getLinks(this);
        showCategories();
    }

    // the categories whose name matches the search field (CategoryNameMatcher.nameContains), in order
    private void showCategories() {
        String query = mSearch.getText().toString();
        List<VideoTagsDb.Category> shown = new ArrayList<>();
        for (VideoTagsDb.Category category : mCategories)
            if (CategoryNameMatcher.nameContains(category.name, query)) shown.add(category);
        mAdapter.set(shown, mCounts, mStrings, mLinks);
        mSearch.setVisibility(mCategories.isEmpty() ? View.GONE : View.VISIBLE);
        mList.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        mEmpty.setText(mCategories.isEmpty() ? R.string.video_tags_no_categories : R.string.video_tags_no_match);
        mEmpty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** @return the category with that id as it is now (renamed maybe), or null if it no longer exists */
    private VideoTagsDb.Category find(long categoryId) {
        for (VideoTagsDb.Category category : mCategories)
            if (category.id == categoryId) return category;
        return null;
    }

    /** @return true if b is linked to a: adding b adds a */
    private boolean isLinked(long b, long a) {
        Set<Long> to = mLinks.get(b);
        return to != null && to.contains(a);
    }

    /** @return the pill text of the link from the category to the other one: an arrow, then the other's name */
    private String linkLabel(long categoryId, VideoTagsDb.Category other) {
        return (isLinked(other.id, categoryId) ? TWO_WAY : ONE_WAY) + other.name;
    }

    /** @return the text of a string pill: a regular expression between slashes */
    private static String stringLabel(VideoTagsDb.CategoryString string) {
        return string.regex ? "/" + string.text + "/" : string.text;
    }

    /** The views of the dialog of a category, which follow its changes. */
    private final class CategoryDialog {
        final long categoryId;
        AlertDialog dialog;
        Button playerButton;
        ChipGroup links;
        TextView linkedFrom;
        TextView stringsTitle;
        ChipGroup strings;
        TextView exceptTitle;
        ChipGroup exceptStrings;

        CategoryDialog(long categoryId) {
            this.categoryId = categoryId;
        }
    }

    /**
     * The videos suggested for the category, renaming it, its player, its links, the strings attached to it, a field to attach
     * another, and deleting the category.
     */
    private void showCategory(VideoTagsDb.Category category) {
        final CategoryDialog d = new CategoryDialog(category.id);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_category_strings, null);
        final EditText field = content.findViewById(R.id.dialog_category_new_string);
        final CheckBox regex = content.findViewById(R.id.dialog_category_string_regex);
        final CheckBox except = content.findViewById(R.id.dialog_category_string_except);
        d.playerButton = content.findViewById(R.id.dialog_category_player);
        d.links = content.findViewById(R.id.dialog_category_links);
        d.linkedFrom = content.findViewById(R.id.dialog_category_linked_from);
        d.stringsTitle = content.findViewById(R.id.dialog_category_strings_title);
        d.strings = content.findViewById(R.id.dialog_category_strings);
        d.exceptTitle = content.findViewById(R.id.dialog_category_except_title);
        d.exceptStrings = content.findViewById(R.id.dialog_category_except_strings);
        showPlayer(category, d.playerButton);
        d.playerButton.setOnClickListener(v -> choosePlayer(category, d.playerButton));
        content.findViewById(R.id.dialog_category_rename).setOnClickListener(v -> showRename(d));
        content.findViewById(R.id.dialog_category_suggested).setOnClickListener(v -> SuggestedVideosActivity.start(this, d.categoryId));
        regex.setOnCheckedChangeListener((b, checked) ->
                field.setHint(checked ? R.string.video_tags_new_regex : R.string.video_tags_new_string));
        d.dialog = builder
                .setTitle(category.name)
                .setView(content)
                .setNeutralButton(R.string.video_tags_delete_category, (dialog, which) -> confirmDelete(category))
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> {
                    if (mDialog == dialog) mDialog = null;
                    finishIfDone();
                })
                .create();
        Runnable attach = () -> attachString(d, field, regex.isChecked(), except.isChecked());
        content.findViewById(R.id.dialog_category_add_string).setOnClickListener(v -> attach.run());
        field.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            attach.run();
            return true;
        });
        fillLinks(d);
        fillStrings(d);
        // the keyboard only comes when the field is tapped
        d.dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        mDialog = d.dialog;
        d.dialog.show();
    }

    /** The player the category opens its videos with, on the button that changes it. */
    private void showPlayer(VideoTagsDb.Category category, Button button) {
        String player = VideoTagsDb.INSTANCE.getPlayer(this, category.id);
        String label = player == null ? null : CategoryPlayers.label(this, player);
        // an app that was uninstalled is no player any more
        button.setText(getString(R.string.video_tags_player_summary,
                label == null ? getString(R.string.video_tags_player_none) : label));
    }

    /** Nova's player or an installed app, or none to follow the player setting. */
    private void choosePlayer(VideoTagsDb.Category category, Button button) {
        final Map<String, String> apps = CategoryPlayers.installedApps(this);
        final List<String> players = new ArrayList<>(); // null: none
        final List<CharSequence> labels = new ArrayList<>();
        players.add(null);
        labels.add(getString(R.string.video_tags_player_none));
        players.add(CategoryPlayers.NOVA);
        labels.add(getString(R.string.video_tags_player_nova));
        for (Map.Entry<String, String> app : apps.entrySet()) {
            players.add(app.getKey());
            labels.add(app.getValue());
        }
        String current = VideoTagsDb.INSTANCE.getPlayer(this, category.id);
        int checked = players.indexOf(current);
        new AlertDialog.Builder(this)
                .setTitle(R.string.video_tags_player_title)
                .setSingleChoiceItems(labels.toArray(new CharSequence[0]), Math.max(checked, 0), (dialog, which) -> {
                    dialog.dismiss();
                    VideoTagsDb.INSTANCE.setPlayer(this, category.id, players.get(which));
                    showPlayer(category, button);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Asks for the new name; the category keeps its videos and the new name brings the ones it matches. */
    private void showRename(CategoryDialog d) {
        VideoTagsDb.Category category = find(d.categoryId);
        if (category == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_library_name, null);
        final EditText field = content.findViewById(R.id.dialog_library_name);
        field.setHint(R.string.video_tags_category_name);
        field.setText(category.name);
        field.selectAll();
        final AlertDialog dialog = builder
                .setTitle(R.string.video_tags_rename_category)
                .setView(content)
                .setPositiveButton(android.R.string.ok, null) // set below, so that a refused name keeps the dialog
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(di -> {
                    if (mSubDialog == di) mSubDialog = null;
                    finishIfDone();
                })
                .create();
        dialog.setOnShowListener(di -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String name = field.getText().toString();
            if (name.trim().equals(category.name)) {
                dialog.dismiss();
                return;
            }
            final Context context = getApplicationContext();
            mWorker.execute(() -> {
                // -1: refused, the name is blank or another category's
                final int got = CategoryAutoTagger.renameCategory(context, d.categoryId, name);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (got < 0) {
                        Toast.makeText(this, R.string.video_tags_name_taken, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    dialog.dismiss();
                    Toast.makeText(this, getResources().getQuantityString(R.plurals.video_tags_renamed, got, got),
                            Toast.LENGTH_SHORT).show();
                    refresh();
                    VideoTagsDb.Category renamed = find(d.categoryId);
                    if (renamed != null && d.dialog.isShowing()) d.dialog.setTitle(renamed.name);
                });
            });
        }));
        field.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        mSubDialog = dialog;
        dialog.show();
    }

    /** The categories this one is linked to as pills, a pill to link another one, and the ones linked to it. */
    private void fillLinks(CategoryDialog d) {
        d.links.removeAllViews();
        List<String> from = new ArrayList<>();
        for (VideoTagsDb.Category other : mCategories) {
            if (other.id == d.categoryId) continue;
            if (isLinked(d.categoryId, other.id)) {
                String label = linkLabel(d.categoryId, other);
                CategoryPills.add(d.links, label, true, label, v -> showLinkOptions(d, other));
            } else if (isLinked(other.id, d.categoryId)) {
                from.add(other.name);
            }
        }
        CategoryPills.add(d.links, getString(R.string.video_tags_link_add), false,
                getString(R.string.video_tags_link_add), v -> showLinkPicker(d));
        d.linkedFrom.setVisibility(from.isEmpty() ? View.GONE : View.VISIBLE);
        d.linkedFrom.setText(getString(R.string.video_tags_linked_from, TextUtils.join(", ", from)));
    }

    /** Making the link two-way or one-way, or removing it. */
    private void showLinkOptions(CategoryDialog d, VideoTagsDb.Category other) {
        final boolean twoWay = isLinked(other.id, d.categoryId);
        CharSequence[] items = {
                getString(twoWay ? R.string.video_tags_link_make_one_way : R.string.video_tags_link_make_two_way),
                getString(R.string.video_tags_link_remove)};
        final Context context = getApplicationContext();
        mSubDialog = new AlertDialog.Builder(this)
                .setTitle(linkLabel(d.categoryId, other))
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        changeLinks(d, () -> VideoTagsDb.INSTANCE.setTwoWay(context, d.categoryId, other.id, !twoWay));
                    } else {
                        changeLinks(d, () -> {
                            VideoTagsDb.INSTANCE.unlink(context, d.categoryId, other.id);
                            return 0;
                        });
                    }
                })
                .setOnDismissListener(dialog -> {
                    if (mSubDialog == dialog) mSubDialog = null;
                    finishIfDone();
                })
                .show();
    }

    /** The categories this one is not linked to yet, as pills with a search field; a tap links it. */
    private void showLinkPicker(CategoryDialog d) {
        VideoTagsDb.Category category = find(d.categoryId);
        if (category == null) return;
        final List<VideoTagsDb.Category> others = new ArrayList<>();
        for (VideoTagsDb.Category other : mCategories)
            if (other.id != d.categoryId && !isLinked(d.categoryId, other.id)) others.add(other);
        if (others.isEmpty()) {
            Toast.makeText(this, R.string.video_tags_link_none, Toast.LENGTH_SHORT).show();
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_video_categories, null);
        final EditText search = content.findViewById(R.id.dialog_category_search);
        final ChipGroup pills = content.findViewById(R.id.dialog_category_chips);
        final TextView noMatch = content.findViewById(R.id.dialog_category_no_match);
        final CheckBox twoWay = content.findViewById(R.id.dialog_category_two_way);
        twoWay.setVisibility(View.VISIBLE);
        final AlertDialog dialog = builder
                .setTitle(getString(R.string.video_tags_link_title, category.name))
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(di -> {
                    if (mSubDialog == di) mSubDialog = null;
                    finishIfDone();
                })
                .create();
        final Context context = getApplicationContext();
        final Runnable fill = () -> {
            String query = search.getText().toString();
            pills.removeAllViews();
            for (VideoTagsDb.Category other : others) {
                if (!CategoryNameMatcher.nameContains(other.name, query)) continue;
                CategoryPills.add(pills, other.name, false, getString(R.string.video_tags_pill_add, other.name), v -> {
                    final boolean both = twoWay.isChecked();
                    dialog.dismiss();
                    changeLinks(d, () -> VideoTagsDb.INSTANCE.link(context, d.categoryId, other.id, both));
                });
            }
            boolean searching = !CategoryNameMatcher.normalize(query).isEmpty();
            noMatch.setVisibility(searching && pills.getChildCount() == 0 ? View.VISIBLE : View.GONE);
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                fill.run();
            }
        });
        fill.run();
        // the keyboard only comes when the search field is tapped
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        mSubDialog = dialog;
        dialog.show();
    }

    /** A change of links that may add videos to categories, made in the background. */
    private interface LinkChange {
        /** @return how many videos got a category, or -1 if nothing changed */
        int run();
    }

    private void changeLinks(CategoryDialog d, LinkChange change) {
        mWorker.execute(() -> {
            final int got = change.run();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (got > 0) Toast.makeText(this, getResources().getQuantityString(R.plurals.video_tags_link_added, got, got),
                        Toast.LENGTH_SHORT).show();
                showChange(d);
            });
        });
    }

    /** The strings attached to the category as pills, the ones giving it, then the except strings. */
    private void fillStrings(CategoryDialog d) {
        d.strings.removeAllViews();
        d.exceptStrings.removeAllViews();
        List<VideoTagsDb.CategoryString> strings = mStrings.get(d.categoryId);
        if (strings != null) {
            for (VideoTagsDb.CategoryString string : strings) {
                String label = stringLabel(string);
                CategoryPills.add(string.exclude ? d.exceptStrings : d.strings, label, true,
                        getString(R.string.video_tags_pill_remove, label), v -> detachString(d, string.text));
            }
        }
        d.stringsTitle.setVisibility(d.strings.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        d.exceptTitle.setVisibility(d.exceptStrings.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    private void attachString(CategoryDialog d, EditText field, boolean regex, boolean except) {
        final String string = field.getText().toString();
        if (string.trim().isEmpty() || (!regex && CategoryNameMatcher.fold(string).isEmpty())) return;
        if (regex && CategoryNameMatcher.compileRegex(string) == null) {
            // the text stays, to be corrected
            Toast.makeText(this, R.string.video_tags_regex_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        field.setText("");
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            // null: not attached, because it already is or the category is gone
            final CategoryAutoTagger.Change change = CategoryAutoTagger.attachString(context, d.categoryId, string, regex, except);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (change == null) Toast.makeText(this, R.string.video_tags_string_taken, Toast.LENGTH_SHORT).show();
                else showCount(change);
                showChange(d);
            });
        });
    }

    private void detachString(CategoryDialog d, String string) {
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            final CategoryAutoTagger.Change change = CategoryAutoTagger.detachString(context, d.categoryId, string);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                showCount(change);
                showChange(d);
            });
        });
    }

    // how many videos got or lost the category, when some did
    private void showCount(CategoryAutoTagger.Change change) {
        if (change.got > 0) Toast.makeText(this, getResources().getQuantityString(R.plurals.video_tags_string_added,
                change.got, change.got), Toast.LENGTH_SHORT).show();
        else if (change.lost > 0) Toast.makeText(this, getResources().getQuantityString(R.plurals.video_tags_string_removed,
                change.lost, change.lost), Toast.LENGTH_SHORT).show();
    }

    // the category goes when a string leaves it without videos, and its dialog with it
    private void showChange(CategoryDialog d) {
        refresh();
        if (!d.dialog.isShowing()) return;
        if (find(d.categoryId) == null) {
            d.dialog.dismiss();
            return;
        }
        fillLinks(d);
        fillStrings(d);
    }

    private void confirmDelete(VideoTagsDb.Category category) {
        Integer count = VideoTagsDb.INSTANCE.getVideoCounts(this).get(category.id);
        int videos = count == null ? 0 : count;
        VideoTagsDb.Category current = find(category.id);
        String name = current != null ? current.name : category.name;
        mDialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.video_tags_delete_title, name))
                .setMessage(getResources().getQuantityString(R.plurals.video_tags_delete_message, videos, videos))
                .setPositiveButton(R.string.video_tags_delete, (dialog, which) -> {
                    VideoTagsDb.INSTANCE.deleteCategory(this, category.id);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> {
                    if (mDialog == dialog) mDialog = null;
                    finishIfDone();
                })
                .show();
    }

    private class CategoriesAdapter extends RecyclerView.Adapter<CategoriesAdapter.Holder> {
        private final List<VideoTagsDb.Category> mCategories = new ArrayList<>();
        private final Map<Long, Integer> mCounts = new HashMap<>();
        private final Map<Long, List<VideoTagsDb.CategoryString>> mStrings = new HashMap<>();
        private final Map<Long, Set<Long>> mLinks = new HashMap<>();
        private final Map<Long, VideoTagsDb.Category> mById = new HashMap<>();

        @SuppressLint("NotifyDataSetChanged")
        void set(List<VideoTagsDb.Category> categories, Map<Long, Integer> counts,
                 Map<Long, List<VideoTagsDb.CategoryString>> strings, Map<Long, Set<Long>> links) {
            mCategories.clear();
            mCategories.addAll(categories);
            mCounts.clear();
            mCounts.putAll(counts);
            mStrings.clear();
            mStrings.putAll(strings);
            mLinks.clear();
            mLinks.putAll(links);
            mById.clear();
            // the linked categories may be out of the search: every category
            for (VideoTagsDb.Category category : VideoCategoriesActivity.this.mCategories) mById.put(category.id, category);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_video_category, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            VideoTagsDb.Category category = mCategories.get(position);
            Integer count = mCounts.get(category.id);
            int videos = count == null ? 0 : count;
            holder.name.setText(category.name);
            holder.count.setText(getResources().getQuantityString(R.plurals.video_tags_video_count, videos, videos));
            String strings = stringsSummary(mStrings.get(category.id));
            holder.strings.setVisibility(strings == null ? View.GONE : View.VISIBLE);
            holder.strings.setText(strings);
            List<String> linked = new ArrayList<>();
            Set<Long> to = mLinks.get(category.id);
            for (long id : to == null ? Collections.<Long>emptySet() : to) {
                VideoTagsDb.Category other = mById.get(id);
                if (other != null) linked.add(linkLabel(category.id, other));
            }
            holder.links.setVisibility(linked.isEmpty() ? View.GONE : View.VISIBLE);
            holder.links.setText(getString(R.string.video_tags_links_summary, TextUtils.join(", ", linked)));
            holder.itemView.setOnClickListener(v -> showCategory(category));
        }

        // "File names with: a, /b+/ · Except: c", or null without strings
        private String stringsSummary(List<VideoTagsDb.CategoryString> strings) {
            if (strings == null || strings.isEmpty()) return null;
            List<String> give = new ArrayList<>();
            List<String> except = new ArrayList<>();
            for (VideoTagsDb.CategoryString string : strings) (string.exclude ? except : give).add(stringLabel(string));
            List<String> parts = new ArrayList<>();
            if (!give.isEmpty()) parts.add(getString(R.string.video_tags_strings_summary, TextUtils.join(", ", give)));
            if (!except.isEmpty()) parts.add(getString(R.string.video_tags_strings_except_summary, TextUtils.join(", ", except)));
            return TextUtils.join(" · ", parts);
        }

        @Override
        public int getItemCount() {
            return mCategories.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView name;
            final TextView count;
            final TextView strings;
            final TextView links;

            Holder(View view) {
                super(view);
                name = view.findViewById(R.id.main);
                count = view.findViewById(R.id.secondary);
                strings = view.findViewById(R.id.tertiary);
                links = view.findViewById(R.id.links);
            }
        }
    }
}
