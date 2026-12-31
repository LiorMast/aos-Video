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

import android.os.Bundle;
import android.view.MenuItem;

import androidx.appcompat.app.AppCompatActivity;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.MiscUtils;
import com.archos.mediacenter.video.utils.ThemeManager;

/**
 * Shows a list of videos (BrowserByRankedVideos) over the page it is opened from. It is not a page of
 * MainActivity, which is singleTask: opening one would close the page this one goes back to.
 */
abstract class RankedVideosActivity extends AppCompatActivity {

    /** @return the list, or null if there is nothing to show it for */
    abstract BrowserByRankedVideos createPage();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager themeManager = ThemeManager.getInstance(this);
        setTheme(themeManager.isBlackTheme() ? R.style.ArchosThemeBlack : R.style.ArchosThemeBlue);
        super.onCreate(savedInstanceState);
        themeManager.applyWindowTheme(this);
        setContentView(R.layout.ranked_videos_activity);
        MiscUtils.applySystemWindowInsets(findViewById(R.id.root), true, (v, left, top, right, bottom) ->
                v.setPadding(left, top, right, bottom));
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        if (savedInstanceState != null) return;
        BrowserByRankedVideos page = createPage();
        if (page == null) finish();
        else getSupportFragmentManager().beginTransaction().replace(R.id.root, page).commit();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
