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

import android.content.Context;
import android.text.format.DateFormat;

import androidx.appcompat.app.AlertDialog;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.filebrowsing.FolderShuffle;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** The choice between the current shuffle, the previous ones and the sort order. */
public final class ShuffleHistoryDialog {

    private ShuffleHistoryDialog() {
    }

    /**
     * @param onChosen called once the shuffle shows another order
     * @param onDismiss called when the dialog goes away
     */
    public static AlertDialog show(Context context, FolderShuffle shuffle, Runnable onChosen, Runnable onDismiss) {
        java.text.DateFormat timeFormat = DateFormat.getTimeFormat(context);
        List<CharSequence> choices = new ArrayList<>();
        if (shuffle.isShuffled())
            choices.add(context.getString(R.string.shuffle_history_current, timeFormat.format(new Date(shuffle.getCurrent().createdAtMs))));
        List<FolderShuffle.Entry> previous = shuffle.getPrevious();
        for (int i = 0; i < previous.size(); i++) {
            String time = timeFormat.format(new Date(previous.get(i).createdAtMs));
            choices.add(i == 0 ? context.getString(R.string.shuffle_history_previous, time)
                    : context.getResources().getQuantityString(R.plurals.shuffle_history_ago, i + 1, i + 1, time));
        }
        choices.add(context.getString(R.string.shuffle_history_sorted));
        final int firstPrevious = shuffle.isShuffled() ? 1 : 0;
        final int sorted = choices.size() - 1;
        final int checked = shuffle.isShuffled() ? 0 : sorted;
        return new AlertDialog.Builder(context)
                .setTitle(R.string.shuffle_history)
                .setSingleChoiceItems(choices.toArray(new CharSequence[0]), checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == checked) return;
                    if (which == sorted) shuffle.showSorted();
                    else shuffle.select(which - firstPrevious);
                    onChosen.run();
                })
                .setOnDismissListener(dialog -> onDismiss.run())
                .show();
    }
}
