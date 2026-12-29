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

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.View;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

/**
 * The white pills of the category dialogs: solid for what is there (tap to remove it),
 * a white outline for what is not (tap to add it). The ChipGroup needs a MaterialComponents
 * theme, e.g. Theme.MaterialComponents.Bridge over the app's AppCompat themes.
 */
public final class CategoryPills {

    // text of a solid pill
    private static final int DARK_TEXT = 0xFF222222;

    private CategoryPills() {
    }

    public static Chip add(ChipGroup group, CharSequence text, boolean solid, CharSequence description,
                           View.OnClickListener onClick) {
        Context context = group.getContext();
        int foreground = solid ? DARK_TEXT : Color.WHITE;
        Chip pill = new Chip(context);
        pill.setText(text);
        pill.setCheckable(false);
        pill.setChipIconVisible(false);
        pill.setTextColor(foreground);
        pill.setChipBackgroundColor(ColorStateList.valueOf(solid ? Color.WHITE : Color.TRANSPARENT));
        pill.setChipStrokeColor(ColorStateList.valueOf(Color.WHITE));
        pill.setChipStrokeWidth(solid ? 0
                : TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, context.getResources().getDisplayMetrics()));
        pill.setContentDescription(description);
        pill.setOnClickListener(onClick);
        group.addView(pill);
        return pill;
    }

    /** Adds a cross at the end of the pill, which does something else than the pill. */
    public static void addCross(Chip pill, CharSequence description, View.OnClickListener onClick) {
        pill.setCloseIconVisible(true);
        pill.setCloseIconTint(ColorStateList.valueOf(pill.getCurrentTextColor()));
        pill.setCloseIconContentDescription(description);
        pill.setOnCloseIconClickListener(v -> {
            if (pill.isEnabled()) onClick.onClick(v); // the chip itself doesn't look
        });
    }

    /**
     * A long press opens the category's settings over the page (VideoCategoriesActivity.forCategory). The
     * page only pauses: it picks up a rename or a deletion in its onResume.
     */
    public static void openSettingsOnLongPress(View pill, long categoryId) {
        pill.setOnLongClickListener(v -> {
            Context context = v.getContext();
            context.startActivity(VideoCategoriesActivity.forCategory(context, categoryId));
            return true;
        });
    }
}
