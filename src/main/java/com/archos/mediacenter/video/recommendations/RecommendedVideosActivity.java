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

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.utils.MiscUtils;
import com.archos.mediacenter.video.utils.ThemeManager;

import java.util.List;

/**
 * The page with all the videos recommended for one of them, the best first. It is not a page of
 * MainActivity, which is singleTask: opening one would close the details page this one goes back to.
 */
public class RecommendedVideosActivity extends AppCompatActivity {

    private static final String EXTRA_VIDEO = "VIDEO";
    private static final int MAX_VIDEOS = 200;

    private Runnable mCancel = () -> { };

    /** @param video a video of the library */
    public static void start(Context context, Video video) {
        context.startActivity(new Intent(context, RecommendedVideosActivity.class).putExtra(EXTRA_VIDEO, video));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager themeManager = ThemeManager.getInstance(this);
        setTheme(themeManager.isBlackTheme() ? R.style.ArchosThemeBlack : R.style.ArchosThemeBlue);
        super.onCreate(savedInstanceState);
        themeManager.applyWindowTheme(this);
        setContentView(R.layout.recommended_videos_activity);
        MiscUtils.applySystemWindowInsets(findViewById(R.id.root), true, (v, left, top, right, bottom) ->
                v.setPadding(left, top, right, bottom));
        Video video = getVideo();
        if (video == null) {
            finish();
            return;
        }
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setSubtitle(video.getName());
        }
        int width = getResources().getDisplayMetrics().widthPixels;
        int columns = Math.max(2, width / getResources().getDimensionPixelSize(R.dimen.recommended_page_item_width));
        RecommendedVideosAdapter adapter = new RecommendedVideosAdapter(this, ViewGroup.LayoutParams.MATCH_PARENT,
                width / columns * 9 / 16);
        RecyclerView grid = findViewById(R.id.recommended_videos);
        grid.setLayoutManager(new GridLayoutManager(this, columns));
        grid.setAdapter(adapter);
        // once: a video watched from here keeps its place until the page is opened again
        mCancel = Recommendations.load(this, video, MAX_VIDEOS, videos -> show(adapter, videos));
    }

    @SuppressWarnings("deprecation") // getSerializableExtra: the typed form is API 33+
    private Video getVideo() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? getIntent().getSerializableExtra(EXTRA_VIDEO, Video.class)
                : (Video) getIntent().getSerializableExtra(EXTRA_VIDEO);
    }

    private void show(RecommendedVideosAdapter adapter, List<Video> videos) {
        findViewById(R.id.progress).setVisibility(View.GONE);
        adapter.set(videos);
        if (!videos.isEmpty()) return;
        TextView empty = findViewById(R.id.empty_textview);
        empty.setText(Recommendations.getWeights(this).areZero() ? R.string.recommended_no_weight : R.string.recommended_none);
        empty.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        mCancel.run();
        super.onDestroy();
    }
}
