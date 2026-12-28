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
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class RecommendedVideosRowTest {

    // a row 100 pixels wide of views 60 pixels wide
    private static RecommendedVideosRow row(int count) {
        RecommendedVideosRow row = new RecommendedVideosRow(ApplicationProvider.getApplicationContext(), null);
        row.setLayoutManager(new LinearLayoutManager(row.getContext(), LinearLayoutManager.HORIZONTAL, false));
        row.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                View view = new View(parent.getContext());
                view.setLayoutParams(new RecyclerView.LayoutParams(60, 40));
                return new RecyclerView.ViewHolder(view) { };
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            }

            @Override
            public int getItemCount() {
                return count;
            }
        });
        row.measure(View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY));
        row.layout(0, 0, 100, 40);
        return row;
    }

    /** ViewPager turns its page when what is under the finger can't scroll that way. */
    @Test
    public void aSwipeOnTheRowNeverTurnsThePage() {
        RecommendedVideosRow row = row(3);
        assertTrue("backwards at its start", row.canScrollHorizontally(-1));
        row.scrollBy(1000, 0);
        assertTrue("forwards at its end", row.canScrollHorizontally(1));
    }

    @Test
    public void anEmptyRowKeepsNoSwipe() {
        assertFalse(row(0).canScrollHorizontally(1));
    }
}
