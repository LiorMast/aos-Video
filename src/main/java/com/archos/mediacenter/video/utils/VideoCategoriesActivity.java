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
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Category settings: the categories with their number of videos, and deleting them. */
public class VideoCategoriesActivity extends AppCompatActivity {

    private RecyclerView mList;
    private TextView mEmpty;
    private final CategoriesAdapter mAdapter = new CategoriesAdapter();
    private AlertDialog mDialog;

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
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void refresh() {
        List<VideoTagsDb.Category> categories = VideoTagsDb.INSTANCE.getAllCategories(this);
        mAdapter.set(categories, VideoTagsDb.INSTANCE.getVideoCounts(this));
        mList.setVisibility(categories.isEmpty() ? View.GONE : View.VISIBLE);
        mEmpty.setVisibility(categories.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void confirmDelete(VideoTagsDb.Category category, int videos) {
        mDialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.video_tags_delete_title, category.name))
                .setMessage(getResources().getQuantityString(R.plurals.video_tags_delete_message, videos, videos))
                .setPositiveButton(R.string.video_tags_delete, (dialog, which) -> {
                    VideoTagsDb.INSTANCE.deleteCategory(this, category.id);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> { if (mDialog == dialog) mDialog = null; })
                .show();
    }

    private class CategoriesAdapter extends RecyclerView.Adapter<CategoriesAdapter.Holder> {
        private final List<VideoTagsDb.Category> mCategories = new ArrayList<>();
        private final Map<Long, Integer> mCounts = new HashMap<>();

        @SuppressLint("NotifyDataSetChanged")
        void set(List<VideoTagsDb.Category> categories, Map<Long, Integer> counts) {
            mCategories.clear();
            mCategories.addAll(categories);
            mCounts.clear();
            mCounts.putAll(counts);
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
            holder.itemView.setOnClickListener(v -> confirmDelete(category, videos));
        }

        @Override
        public int getItemCount() {
            return mCategories.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final TextView name;
            final TextView count;

            Holder(View view) {
                super(view);
                name = view.findViewById(R.id.main);
                count = view.findViewById(R.id.secondary);
            }
        }
    }
}
