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
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import androidx.appcompat.app.AlertDialog;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The player a category opens its videos with (VideoTagsDb.setPlayer): Nova's own, or an installed app
 * given by its package name. A video in categories with different players has one button per player.
 */
public final class CategoryPlayers {

    /** The value of Nova's own player; any other value is the package name of an app. */
    public static final String NOVA = "nova";

    private CategoryPlayers() {
    }

    /** @return the apps that open videos, but this one, by package name, sorted by label */
    public static Map<String, String> installedApps(Context context) {
        PackageManager pm = context.getPackageManager();
        Map<String, String> apps = new LinkedHashMap<>();
        // the filters of the video players list file, content and http, which an intent with a type alone may miss
        for (String url : new String[]{"file:///sdcard/video.mp4", "content://media/external/video/media/1", "http://localhost/video.mp4"}) {
            Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*");
            for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                String name = info.activityInfo.packageName;
                if (!name.equals(context.getPackageName()) && !apps.containsKey(name))
                    apps.put(name, String.valueOf(info.loadLabel(pm)));
            }
        }
        List<Map.Entry<String, String>> entries = new ArrayList<>(apps.entrySet());
        entries.sort((a, b) -> a.getValue().compareToIgnoreCase(b.getValue()));
        Map<String, String> sorted = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : entries) sorted.put(entry.getKey(), entry.getValue());
        return sorted;
    }

    private static boolean isInstalled(Context context, String player) {
        try {
            context.getPackageManager().getPackageInfo(player, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** @return the name to show for the player, or null if the app is gone */
    public static String label(Context context, String player) {
        if (NOVA.equals(player)) return context.getString(R.string.video_tags_player_nova);
        try {
            PackageManager pm = context.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(player, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** @return the players of the categories the video is in, without repeats and the ones whose app is gone */
    public static List<String> forVideo(Context context, String path) {
        List<String> players = new ArrayList<>();
        for (String player : VideoTagsDb.INSTANCE.getPlayers(context, path))
            if (!players.contains(player) && (NOVA.equals(player) || isInstalled(context, player))) players.add(player);
        return players;
    }

    /**
     * Plays the video with the player of its categories; asks which when they differ, plays with the
     * setting's player when they have none.
     */
    public static void start(Context context, Video video, int resume, boolean legacyPlayer, int resumePosition,
                             ExternalPlayerWithResultStarter starter, long playlistId) {
        List<String> players = forVideo(context, video.getFilePath());
        if (players.size() < 2) {
            PlayUtils.startVideo(context, video, resume, legacyPlayer, resumePosition, starter, playlistId,
                    players.isEmpty() ? null : players.get(0));
            return;
        }
        CharSequence[] labels = new CharSequence[players.size()];
        for (int i = 0; i < labels.length; i++)
            labels[i] = context.getString(R.string.video_tags_play_with, label(context, players.get(i)));
        new AlertDialog.Builder(context)
                .setTitle(R.string.video_tags_choose_player)
                .setItems(labels, (dialog, which) -> PlayUtils.startVideo(context, video, resume, legacyPlayer,
                        resumePosition, starter, playlistId, players.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
