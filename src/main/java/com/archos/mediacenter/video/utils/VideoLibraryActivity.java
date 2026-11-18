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
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.utils.ShortcutDbAdapter;
import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.ShortcutDb;
import com.archos.mediaprovider.NetworkScanner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Edits a library: renames or deletes it, adds locations to it (a folder of the device, a network
 * folder already in the video library, or a network shortcut, which may be added to the video library
 * to be scanned) and takes locations out of it. Opened with EXTRA_LIBRARY_ID.
 */
public class VideoLibraryActivity extends AppCompatActivity {

    public static final String EXTRA_LIBRARY_ID = "video_library_id";

    /** A location of the library, and whether the videos in it are in the media library. */
    private static final class Location {
        final String location;
        final boolean indexed;

        Location(String location, boolean indexed) {
            this.location = location;
            this.indexed = indexed;
        }
    }

    private long mLibraryId = -1;
    private VideoTagsDb.Library mLibrary;
    private RecyclerView mList;
    private TextView mEmpty;
    private final LocationsAdapter mAdapter = new LocationsAdapter();
    private AlertDialog mDialog;
    // does what concerns the databases off the main thread, one thing after the other
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<Intent> mFolderPicker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
                String folder = result.getData().getStringExtra(FolderPicker.EXTRA_SELECTED_FOLDER);
                if (folder != null) addLocations(Collections.singletonList(folder));
            });

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mLibraryId = getIntent().getLongExtra(EXTRA_LIBRARY_ID, -1);
        setContentView(R.layout.video_library_activity);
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
        findViewById(R.id.add_location).setOnClickListener(v -> showAddLocation());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onStop() {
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
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, R.string.video_library_rename, Menu.NONE, R.string.video_library_rename);
        menu.add(Menu.NONE, R.string.video_library_delete, Menu.NONE, R.string.video_library_delete);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        } else if (item.getItemId() == R.string.video_library_rename) {
            if (mLibrary != null) showRename(mLibrary);
            return true;
        } else if (item.getItemId() == R.string.video_library_delete) {
            if (mLibrary != null) confirmDelete(mLibrary);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private boolean isGone() {
        return isFinishing() || isDestroyed();
    }

    /** The library and its locations; the network ones are looked up in the video library in the background. */
    private void refresh() {
        mLibrary = VideoTagsDb.INSTANCE.getLibrary(this, mLibraryId);
        if (mLibrary == null) { // deleted
            finish();
            return;
        }
        setTitle(mLibrary.name);
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            List<Location> locations = new ArrayList<>();
            for (String location : VideoTagsDb.INSTANCE.getLocations(context, mLibraryId))
                locations.add(new Location(location, isIndexed(context, location)));
            runOnUiThread(() -> {
                if (isGone()) return;
                mAdapter.set(locations);
                mList.setVisibility(locations.isEmpty() ? View.GONE : View.VISIBLE);
                mEmpty.setVisibility(locations.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    /** The videos of a device folder are in the media library; those of a network folder when it was scanned. */
    private static boolean isIndexed(Context context, String location) {
        return LibraryLocations.isLocal(location)
                || ShortcutDbAdapter.VIDEO.isHimselfOrAncestorShortcut(context, location + "/");
    }

    /** The last folder of the location. */
    private static String displayName(String location) {
        String path = displayPath(location);
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        return name.isEmpty() ? path : name;
    }

    /** The location the way the user knows it: a network address is decoded. */
    private static String displayPath(String location) {
        return LibraryLocations.isLocal(location) ? location : Uri.decode(location);
    }

    // ---- adding locations ----

    private void showAddLocation() {
        CharSequence[] sources = {
                getString(R.string.video_library_source_device),
                getString(R.string.video_library_source_indexed),
                getString(R.string.video_library_source_shortcuts)};
        mDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.video_library_add_location)
                .setItems(sources, (dialog, which) -> {
                    if (which == 0) pickDeviceFolder();
                    else if (which == 1) pickIndexedFolders();
                    else pickShortcuts();
                })
                .setOnDismissListener(dialog -> { if (mDialog == dialog) mDialog = null; })
                .show();
    }

    private void pickDeviceFolder() {
        Intent intent = new Intent(this, FolderPicker.class);
        intent.putExtra(FolderPicker.EXTRA_DIALOG_TITLE, getString(R.string.video_library_add_location));
        mFolderPicker.launch(intent);
    }

    /** The network folders already in the video library. */
    private void pickIndexedFolders() {
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            List<String[]> folders = new ArrayList<>(); // {name, location}
            Cursor c = ShortcutDbAdapter.VIDEO.getAllShortcuts(context, null, null);
            if (c != null) {
                try {
                    int name = c.getColumnIndexOrThrow(ShortcutDbAdapter.KEY_NAME);
                    int path = c.getColumnIndexOrThrow(ShortcutDbAdapter.KEY_PATH);
                    while (c.moveToNext()) folders.add(new String[]{c.getString(name), c.getString(path)});
                } finally {
                    c.close();
                }
            }
            runOnUiThread(() -> chooseFolders(R.string.video_library_source_indexed, R.string.video_library_no_indexed,
                    folders));
        });
    }

    /** The network shortcuts, which may not be in the video library yet. */
    private void pickShortcuts() {
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            List<String[]> folders = new ArrayList<>();
            for (ShortcutDb.Shortcut shortcut : ShortcutDb.STATIC.getAllShortcuts(context))
                folders.add(new String[]{shortcut.name, shortcut.uri});
            runOnUiThread(() -> chooseFolders(R.string.video_library_source_shortcuts, R.string.video_library_no_shortcuts,
                    folders));
        });
    }

    private void chooseFolders(int titleId, int noneId, List<String[]> folders) {
        if (isGone()) return;
        if (folders.isEmpty()) {
            Toast.makeText(this, noneId, Toast.LENGTH_LONG).show();
            return;
        }
        final CharSequence[] names = new CharSequence[folders.size()];
        final boolean[] checked = new boolean[folders.size()];
        for (int i = 0; i < names.length; i++) {
            String name = folders.get(i)[0];
            names[i] = TextUtils.isEmpty(name) ? displayName(folders.get(i)[1]) : name;
        }
        mDialog = new AlertDialog.Builder(this)
                .setTitle(titleId)
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    List<String[]> chosen = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) if (checked[i]) chosen.add(folders.get(i));
                    if (!chosen.isEmpty()) addChosen(chosen);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> { if (mDialog == dialog) mDialog = null; })
                .show();
    }

    /** Adds the folders, after asking to scan the network ones that are not in the video library yet. */
    private void addChosen(List<String[]> chosen) {
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            List<String[]> notIndexed = new ArrayList<>();
            for (String[] folder : chosen)
                if (!isIndexed(context, LibraryLocations.normalize(folder[1]))) notIndexed.add(folder);
            if (notIndexed.isEmpty()) {
                addLocations(locations(chosen));
            } else {
                runOnUiThread(() -> confirmIndex(chosen, notIndexed));
            }
        });
    }

    private void confirmIndex(List<String[]> chosen, List<String[]> notIndexed) {
        if (isGone()) return;
        StringBuilder list = new StringBuilder();
        for (String[] folder : notIndexed) {
            if (list.length() > 0) list.append('\n');
            list.append(displayPath(LibraryLocations.normalize(folder[1])));
        }
        mDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.video_library_index_title)
                .setMessage(getString(R.string.video_library_index_message, list))
                .setPositiveButton(R.string.video_library_index_yes, (dialog, which) -> {
                    final Context context = getApplicationContext();
                    mWorker.execute(() -> {
                        for (String[] folder : notIndexed) addToVideoLibrary(context, folder[0], folder[1]);
                        addLocations(locations(chosen));
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> { if (mDialog == dialog) mDialog = null; })
                .show();
    }

    /**
     * Puts the network folder in the video library and scans it, as "Add to library" does on the
     * Network page, leaving the shortcut where it is.
     */
    private static void addToVideoLibrary(Context context, String name, String uri) {
        if (ShortcutDbAdapter.VIDEO.isShortcut(context, uri) < 0)
            ShortcutDbAdapter.VIDEO.addShortcut(context, new ShortcutDbAdapter.Shortcut(
                    TextUtils.isEmpty(name) ? displayName(uri) : name, uri));
        NetworkScanner.scanVideos(context, Uri.parse(uri));
    }

    private static List<String> locations(List<String[]> folders) {
        List<String> locations = new ArrayList<>();
        for (String[] folder : folders) locations.add(folder[1]);
        return locations;
    }

    /** Adds the locations to the library. Not on the main thread. */
    private void addLocations(List<String> locations) {
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            int added = 0;
            for (String location : locations)
                if (VideoTagsDb.INSTANCE.addLocation(context, mLibraryId, location)) added++;
            final boolean none = added == 0;
            runOnUiThread(() -> {
                if (isGone()) return;
                if (none) Toast.makeText(this, R.string.video_library_already_added, Toast.LENGTH_SHORT).show();
                refresh();
            });
        });
    }

    private void removeLocation(String location) {
        final Context context = getApplicationContext();
        mWorker.execute(() -> {
            VideoTagsDb.INSTANCE.removeLocation(context, mLibraryId, location);
            runOnUiThread(() -> {
                if (!isGone()) refresh();
            });
        });
    }

    // ---- the library itself ----

    private void showRename(VideoTagsDb.Library library) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_library_name, null);
        final EditText field = content.findViewById(R.id.dialog_library_name);
        field.setText(library.name);
        field.selectAll();
        final AlertDialog dialog = builder
                .setTitle(R.string.video_library_rename)
                .setView(content)
                .setPositiveButton(android.R.string.ok, null) // set below, so that a refused name keeps the dialog
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> { if (mDialog == d) mDialog = null; })
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (VideoTagsDb.INSTANCE.renameLibrary(this, library.id, field.getText().toString())) {
                dialog.dismiss();
                refresh();
            } else {
                Toast.makeText(this, R.string.video_library_name_taken, Toast.LENGTH_SHORT).show();
            }
        }));
        field.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        mDialog = dialog;
        dialog.show();
    }

    private void confirmDelete(VideoTagsDb.Library library) {
        mDialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.video_library_delete_title, library.name))
                .setMessage(R.string.video_library_delete_message)
                .setPositiveButton(R.string.video_tags_delete, (dialog, which) -> {
                    VideoTagsDb.INSTANCE.deleteLibrary(this, library.id);
                    finish();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> { if (mDialog == dialog) mDialog = null; })
                .show();
    }

    private class LocationsAdapter extends RecyclerView.Adapter<LocationsAdapter.Holder> {
        private final List<Location> mLocations = new ArrayList<>();

        @SuppressLint("NotifyDataSetChanged")
        void set(List<Location> locations) {
            mLocations.clear();
            mLocations.addAll(locations);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_video_library_location, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Location location = mLocations.get(position);
            String path = displayPath(location.location);
            holder.name.setText(displayName(location.location));
            holder.path.setText(path);
            holder.status.setVisibility(location.indexed ? View.GONE : View.VISIBLE);
            holder.remove.setContentDescription(getString(R.string.video_library_remove_location, path));
            holder.remove.setOnClickListener(v -> removeLocation(location.location));
        }

        @Override
        public int getItemCount() {
            return mLocations.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView name;
            final TextView path;
            final TextView status;
            final ImageButton remove;

            Holder(View view) {
                super(view);
                name = view.findViewById(R.id.main);
                path = view.findViewById(R.id.secondary);
                status = view.findViewById(R.id.tertiary);
                remove = view.findViewById(R.id.remove);
            }
        }
    }
}
