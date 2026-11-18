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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * LibraryLocations: how a location is written, and the where clause finding the videos in it. The
 * clause is run on a real SQLite table, with paths written the way the media library writes them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class LibraryLocationsTest {

    private SQLiteDatabase mDb;

    @Before
    public void setUp() {
        mDb = SQLiteDatabase.create(null);
        mDb.execSQL("CREATE TABLE video (_id INTEGER PRIMARY KEY, _data TEXT)");
    }

    @After
    public void tearDown() {
        mDb.close();
    }

    @Test
    public void aLocalFolderStaysAPathWithoutItsTrailingSlash() {
        assertEquals("/storage/emulated/0/Movies", LibraryLocations.normalize("/storage/emulated/0/Movies/"));
        assertEquals("/storage/emulated/0/Movies", LibraryLocations.normalize("/storage/emulated/0/Movies///"));
        assertEquals("/storage/emulated/0/Movies", LibraryLocations.normalize("  /storage/emulated/0/Movies "));
        assertEquals("the root stays", "/", LibraryLocations.normalize("/"));
    }

    @Test
    public void aFileUriBecomesAPath() {
        assertEquals("/storage/emulated/0/Movies", LibraryLocations.normalize("file:///storage/emulated/0/Movies/"));
        assertEquals("encoded characters are decoded", "/storage/usb/My Movies", LibraryLocations.normalize("file:///storage/usb/My%20Movies"));
        assertEquals("a plus is a plus", "/storage/usb/C++", LibraryLocations.normalize("file:///storage/usb/C++"));
        assertEquals("a bad escape is left alone", "/storage/usb/100%", LibraryLocations.normalize("file:///storage/usb/100%"));
    }

    @Test
    public void aRemoteLocationLosesItsCredentialsAndItsTrailingSlash() {
        assertEquals("smb://nas/movies", LibraryLocations.normalize("smb://nas/movies/"));
        assertEquals("smb://nas/movies", LibraryLocations.normalize("smb://user:secret@nas/movies"));
        assertEquals("smb://nas/movies", LibraryLocations.normalize("smb://user@nas/movies/"));
        assertEquals("sftp://box:2222/videos", LibraryLocations.normalize("sftp://me:pw@box:2222/videos/"));
        assertEquals("smb://nas", LibraryLocations.normalize("smb://admin:pw@nas/"));
        assertEquals("only the authority has credentials", "smb://nas/me@home/films", LibraryLocations.normalize("smb://nas/me@home/films"));
        assertEquals("a percent-encoded path is kept as it is", "smb://nas/My%20Movies/a%23b",
                LibraryLocations.normalize("smb://nas/My%20Movies/a%23b/"));
    }

    @Test
    public void aBlankLocationIsEmpty() {
        assertEquals("", LibraryLocations.normalize(null));
        assertEquals("", LibraryLocations.normalize(""));
        assertEquals("", LibraryLocations.normalize("   "));
    }

    @Test
    public void localMeansAPath() {
        assertTrue(LibraryLocations.isLocal("/storage/emulated/0/Movies"));
        assertFalse(LibraryLocations.isLocal("smb://nas/movies"));
        assertFalse(LibraryLocations.isLocal(null));
    }

    @Test
    public void theSelectionHasOneClausePerDistinctLocation() {
        LibraryLocations.Selection selection = LibraryLocations.selection(Arrays.asList(
                "smb://nas/movies/", "/storage/emulated/0/Movies", "smb://me:pw@nas/movies"));
        assertArrayEquals(new String[]{"smb://nas/movies/", "/storage/emulated/0/Movies/"}, selection.args);
        assertEquals("(substr(_data, 1, 17) = ? OR substr(_data, 1, 27) = ?)", selection.where);
    }

    @Test
    public void noLocationMatchesNothing() {
        LibraryLocations.Selection selection = LibraryLocations.selection(Collections.<String>emptyList());
        assertEquals("0", selection.where);
        assertEquals(0, selection.args.length);
        assertEquals("blank ones count for none", "0",
                LibraryLocations.selection(Arrays.asList(" ", "")).where);
    }

    private void insert(String... paths) {
        for (String path : paths) mDb.execSQL("INSERT INTO video (_data) VALUES (?)", new Object[]{path});
    }

    private List<String> found(String... locations) {
        LibraryLocations.Selection selection = LibraryLocations.selection(Arrays.asList(locations));
        List<String> paths = new ArrayList<>();
        try (Cursor c = mDb.query("video", new String[]{"_data"}, selection.where, selection.args, null, null, "_data")) {
            while (c.moveToNext()) paths.add(c.getString(0));
        }
        return paths;
    }

    @Test
    public void aFolderDoesNotMatchAFolderWhoseNameStartsTheSame() {
        insert("/storage/emulated/0/Movies/a.mkv", "/storage/emulated/0/Movies/sub/b.mkv",
                "/storage/emulated/0/MoviesOld/c.mkv", "/storage/emulated/0/Movies.mkv");
        assertEquals(Arrays.asList("/storage/emulated/0/Movies/a.mkv", "/storage/emulated/0/Movies/sub/b.mkv"),
                found("/storage/emulated/0/Movies"));
        assertEquals("the trailing slash makes no difference", found("/storage/emulated/0/Movies"),
                found("/storage/emulated/0/Movies/"));
    }

    @Test
    public void severalLocationsShowAsOneListWithEachVideoOnce() {
        insert("/storage/emulated/0/Movies/a.mkv", "smb://nas/courses/b.mkv", "smb://nas/courses/git/c.mkv",
                "sftp://box/other/d.mkv");
        // the second location is inside the first: its videos are not listed twice
        assertEquals(Arrays.asList("/storage/emulated/0/Movies/a.mkv", "smb://nas/courses/b.mkv", "smb://nas/courses/git/c.mkv"),
                found("/storage/emulated/0/Movies", "smb://nas/courses", "smb://nas/courses/git"));
    }

    @Test
    public void aRemoteLocationMatchesWhateverTheCredentialsItWasGivenWith() {
        insert("smb://nas/courses/a.mkv");
        assertEquals(Collections.singletonList("smb://nas/courses/a.mkv"), found("smb://user:secret@nas/courses"));
    }

    @Test
    public void percentSignsAndUnderscoresAreNotWildcards() {
        insert("smb://nas/100%25/a.mkv", "smb://nas/1000%25/b.mkv", "smb://nas/my_videos/c.mkv", "smb://nas/myXvideos/d.mkv");
        assertEquals(Collections.singletonList("smb://nas/100%25/a.mkv"), found("smb://nas/100%25"));
        assertEquals(Collections.singletonList("smb://nas/my_videos/c.mkv"), found("smb://nas/my_videos"));
    }

    @Test
    public void thePathIsComparedWithItsCase() {
        insert("/storage/emulated/0/Movies/a.mkv", "/storage/emulated/0/movies/b.mkv");
        assertEquals(Collections.singletonList("/storage/emulated/0/Movies/a.mkv"), found("/storage/emulated/0/Movies"));
    }

    @Test
    public void aFolderNameWithCharactersOutsideTheBasicPlaneIsMeasuredInCharacters() {
        // an emoji is two UTF-16 units and one character: substr counts characters
        insert("/storage/usb/🎬 films/a.mkv", "/storage/usb/🎬 filmsX/b.mkv");
        assertEquals(Collections.singletonList("/storage/usb/🎬 films/a.mkv"),
                found("/storage/usb/🎬 films"));
    }

    @Test
    public void noLocationFindsNoVideo() {
        insert("/storage/emulated/0/Movies/a.mkv");
        assertTrue(found().isEmpty());
    }

    @Test
    public void containsTheVideosOfTheLocationAndItsSubfolders() {
        assertTrue(LibraryLocations.contains("/storage/emulated/0/Movies", "/storage/emulated/0/Movies/a.mkv"));
        assertTrue(LibraryLocations.contains("/storage/emulated/0/Movies/", "/storage/emulated/0/Movies/2024/b.mkv"));
        assertFalse("a sibling with the same start", LibraryLocations.contains("/storage/emulated/0/Movies",
                "/storage/emulated/0/MoviesOld/a.mkv"));
        assertFalse("the folder itself is no video of it", LibraryLocations.contains("/storage/emulated/0/Movies",
                "/storage/emulated/0/Movies"));
        // a location is compared the way the media library writes paths
        assertTrue(LibraryLocations.contains("smb://user:pass@nas/share/", "smb://nas/share/Show/e01.mkv"));
        assertTrue(LibraryLocations.contains("file:///storage/emulated/0/My%20Movies", "/storage/emulated/0/My Movies/a.mkv"));
        assertFalse(LibraryLocations.contains("smb://nas/share", "smb://nas/other/a.mkv"));
        assertFalse("blank location", LibraryLocations.contains("  ", "/a.mkv"));
        assertFalse("no path", LibraryLocations.contains("/storage", null));
    }
}
