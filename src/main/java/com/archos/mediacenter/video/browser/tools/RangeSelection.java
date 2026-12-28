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

package com.archos.mediacenter.video.browser.tools;

import java.util.ArrayList;
import java.util.List;

/**
 * Ticks the items between two taps, as a file manager does with the Shift key held: the item ticked last
 * is the first of the range, and while the range is on, a tap on another one ticks everything between
 * them. The next tap moves that end; what was ticked before the range stays ticked.
 */
final class RangeSelection {

    /** The list the range is in. */
    interface Items {
        /** @return what the item is, whatever its position, or null if ranges skip it or there is none */
        String keyAt(int position);

        boolean isTicked(int position);

        void setTicked(int position, boolean ticked);
    }

    private boolean mOn;
    // the first item of the range, -1 without one; its key tells if the list was put in another order since
    private int mStart = -1;
    private String mStartKey;
    // what the range ticked, to untick when its end moves
    private final List<Integer> mTicked = new ArrayList<>();

    boolean isOn() {
        return mOn;
    }

    /** Turning it on or off keeps every tick. */
    void setOn(boolean on) {
        mOn = on;
        mTicked.clear();
    }

    /** @return true if the next tap ends a range, false if it starts one */
    boolean hasStart() {
        return mStart >= 0;
    }

    /** A tap on an item, whose tick the list has already changed. */
    void onTapped(int position, Items items) {
        String key = items.keyAt(position);
        if (key == null) return;
        if (!mOn) {
            startAt(items.isTicked(position) ? position : -1, key);
            return;
        }
        if (mStart < 0 || !mStartKey.equals(items.keyAt(mStart))) {
            items.setTicked(position, true);
            startAt(position, key);
            return;
        }
        items.setTicked(position, !items.isTicked(position)); // back to what it was before the tap
        for (int ticked : mTicked) items.setTicked(ticked, false);
        mTicked.clear();
        for (int i = Math.min(mStart, position); i <= Math.max(mStart, position); i++) {
            if (items.keyAt(i) == null || items.isTicked(i)) continue;
            items.setTicked(i, true);
            mTicked.add(i);
        }
    }

    private void startAt(int position, String key) {
        mStart = position;
        mStartKey = key;
        mTicked.clear();
    }
}
