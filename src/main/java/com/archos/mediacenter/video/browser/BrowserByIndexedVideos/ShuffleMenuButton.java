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
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.filebrowsing.FolderShuffle;

/**
 * The Shuffle button of the action bar as a view of its own, since a menu item has no long press: a tap
 * shuffles, a long press opens the shuffle history (ShuffleHistoryDialog). In the overflow menu the item
 * still goes through onMenuItemSelected.
 */
public final class ShuffleMenuButton {

    private ShuffleMenuButton() {
    }

    /** @param onHistory called on a long press, see showHistory */
    @SuppressLint("InflateParams") // an action view has no parent until the menu lays it out
    public static void install(Context context, MenuItem item, Runnable onShuffle, Runnable onHistory) {
        View button = LayoutInflater.from(context).inflate(R.layout.action_shuffle_button, null);
        button.setOnClickListener(v -> onShuffle.run());
        button.setOnLongClickListener(v -> {
            onHistory.run();
            return true;
        });
        item.setActionView(button);
    }

    /**
     * Shows the shuffle history, or says there is none before the first shuffle.
     * @return the dialog, or null if there was no history to show
     */
    public static AlertDialog showHistory(Context context, FolderShuffle shuffle, Runnable onChosen, Runnable onDismiss) {
        if (!shuffle.hasHistory()) {
            Toast.makeText(context, R.string.shuffle_history_none, Toast.LENGTH_SHORT).show();
            return null;
        }
        return ShuffleHistoryDialog.show(context, shuffle, onChosen, onDismiss);
    }
}
