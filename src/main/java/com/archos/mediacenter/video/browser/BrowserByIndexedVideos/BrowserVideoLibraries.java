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

package com.archos.mediacenter.video.browser.BrowserByIndexedVideos;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.BrowserCategory;
import com.archos.mediacenter.video.utils.VideoLibraryActivity;
import com.archos.mediacenter.video.utils.VideoTagsDb;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The libraries the user made (VideoTagsDb), with their number of locations and of videos. A tap opens
 * the videos of the library, a long press its edit screen, and the menu makes a new one. When there is
 * only one library, the page opens it at once, the first time it shows: back from it shows the list.
 */
public class BrowserVideoLibraries extends Fragment {

    /** A library with what the list shows about it. */
    private static final class Row {
        final VideoTagsDb.Library library;
        final int locations;
        final int videos;

        Row(VideoTagsDb.Library library, int locations, int videos) {
            this.library = library;
            this.locations = locations;
            this.videos = videos;
        }
    }

    private static final String STATE_AUTO_OPEN_DONE = "auto_open_done";

    private RecyclerView mList;
    private TextView mEmpty;
    // the single library was opened already (or there was not just one): showing the page again lists them
    private boolean mAutoOpenDone;
    private final LibrariesAdapter mAdapter = new LibrariesAdapter();
    private AlertDialog mDialog;
    // counting the videos of the libraries goes through the media library: off the main thread
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) mAutoOpenDone = savedInstanceState.getBoolean(STATE_AUTO_OPEN_DONE, false);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_AUTO_OPEN_DONE, mAutoOpenDone);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.video_libraries_page, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mEmpty = view.findViewById(R.id.empty_textview);
        mList = view.findViewById(R.id.recycler_view);
        mList.setLayoutManager(new LinearLayoutManager(requireContext()));
        mList.setAdapter(mAdapter);
        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menu.add(Menu.NONE, R.string.video_library_new, Menu.NONE, R.string.video_library_new)
                        .setIcon(R.drawable.ic_menu_add)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem item) {
                if (item.getItemId() != R.string.video_library_new) return false;
                showNewLibrary();
                return true;
            }
        }, getViewLifecycleOwner());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!mAutoOpenDone) {
            mAutoOpenDone = true;
            List<VideoTagsDb.Library> libraries = VideoTagsDb.INSTANCE.getLibraries(requireContext());
            if (libraries.size() == 1) {
                // nothing of the list shows on the way to the library
                mList.setVisibility(View.GONE);
                mEmpty.setVisibility(View.GONE);
                open(libraries.get(0));
                return;
            }
        }
        // back from a library page, which had its own title
        if (getActivity() != null && ((AppCompatActivity) getActivity()).getSupportActionBar() != null)
            ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(R.string.video_libraries_page_title);
        refresh();
    }

    @Override
    public void onStop() {
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
        super.onStop();
    }

    @Override
    public void onDestroy() {
        mWorker.shutdownNow();
        super.onDestroy();
    }

    /** Lists the libraries at once, then counts the videos of each in the background. */
    private void refresh() {
        final Context context = requireContext().getApplicationContext();
        mWorker.execute(() -> {
            VideoTagsDb db = VideoTagsDb.INSTANCE;
            Map<Long, Integer> locationCounts = db.getLocationCounts(context);
            List<Row> rows = new ArrayList<>();
            for (VideoTagsDb.Library library : db.getLibraries(context)) {
                Integer locations = locationCounts.get(library.id);
                rows.add(new Row(library, locations == null ? 0 : locations,
                        BrowserByVideoLibrary.countVideos(context, db.getLocations(context, library.id))));
            }
            if (getActivity() == null) return;
            getActivity().runOnUiThread(() -> {
                // the page may be gone by now
                if (!isAdded() || getView() == null) return;
                mAdapter.set(rows);
                mList.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
                mEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void open(VideoTagsDb.Library library) {
        BrowserCategory category = (BrowserCategory) getParentFragmentManager().findFragmentById(R.id.category);
        if (category != null) category.startContent(BrowserByVideoLibrary.forLibrary(library.id));
    }

    private void edit(long libraryId) {
        startActivity(new Intent(requireContext(), VideoLibraryActivity.class)
                .putExtra(VideoLibraryActivity.EXTRA_LIBRARY_ID, libraryId));
    }

    /** Asks for a name, makes the library, and opens its edit screen to add its locations. */
    private void showNewLibrary() {
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext());
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_library_name, null);
        final EditText field = content.findViewById(R.id.dialog_library_name);
        final AlertDialog dialog = builder
                .setTitle(R.string.video_library_new)
                .setView(content)
                .setPositiveButton(android.R.string.ok, null) // set below, so that a refused name keeps the dialog
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> { if (mDialog == d) mDialog = null; })
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            VideoTagsDb.Library library = VideoTagsDb.INSTANCE.createLibrary(requireContext(), field.getText().toString());
            if (library == null) {
                Toast.makeText(requireContext(), R.string.video_library_name_taken, Toast.LENGTH_SHORT).show();
            } else {
                dialog.dismiss();
                edit(library.id);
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

    private class LibrariesAdapter extends RecyclerView.Adapter<LibrariesAdapter.Holder> {
        private final List<Row> mRows = new ArrayList<>();

        @SuppressLint("NotifyDataSetChanged")
        void set(List<Row> rows) {
            mRows.clear();
            mRows.addAll(rows);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            // the row of the Category settings screen: a name and two lines under it
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_video_category, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Row row = mRows.get(position);
            holder.name.setText(row.library.name);
            holder.locations.setText(row.locations == 0
                    ? getString(R.string.video_library_no_location)
                    : getResources().getQuantityString(R.plurals.video_library_location_count, row.locations, row.locations));
            holder.videos.setText(getResources().getQuantityString(R.plurals.video_tags_video_count, row.videos, row.videos));
            holder.videos.setVisibility(View.VISIBLE);
            holder.itemView.setOnClickListener(v -> open(row.library));
            holder.itemView.setOnLongClickListener(v -> {
                edit(row.library.id);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return mRows.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView name;
            final TextView locations;
            final TextView videos;

            Holder(View view) {
                super(view);
                name = view.findViewById(R.id.main);
                locations = view.findViewById(R.id.secondary);
                videos = view.findViewById(R.id.tertiary);
            }
        }
    }
}
