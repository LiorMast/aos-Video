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

/** The page with the videos that may belong to a category. */
public class SuggestedVideosActivity extends RankedVideosActivity {

    private static final String EXTRA_CATEGORY_ID = "category_id";

    public static void start(Context context, long categoryId) {
        context.startActivity(new Intent(context, SuggestedVideosActivity.class).putExtra(EXTRA_CATEGORY_ID, categoryId));
    }

    @Override
    BrowserByRankedVideos createPage() {
        return BrowserSuggestedVideos.forCategory(getIntent().getLongExtra(EXTRA_CATEGORY_ID, -1));
    }
}
