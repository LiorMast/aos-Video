# Video Module Test Guide

This document describes how to run and create unit/functional tests for the `Video` module, as well as how to use the CLI extraction tool to capture real-world video track selection test cases.

---

## Running the Unit Test Suite

Run tests from the `Video` directory:

```bash
cd Video
./gradlew testNoamazonDebugUnitTest
```

Or run offline when dependencies are already cached:

```bash
./gradlew --offline testNoamazonDebugUnitTest
```

With a JDK newer than the ones Robolectric knows (seen with 25), the classes without an `sdk` in their `@Config` (`SortUtilsTest`, `CategoryRowsDiffTest`) fail with an `IllegalAccessException`. Let them reach the JDK class for that run:

```bash
JAVA_TOOL_OPTIONS="--add-exports=java.base/jdk.internal.access=ALL-UNNAMED" ./gradlew testNoamazonDebugUnitTest
```

On a loaded machine a full run can fail one to three tests at random, for reasons that are in the tests: a null `activityThread` (the `nova-deferred-init` thread that `CustomApplication` starts in one test posts its work into the setup of the next one), a `FileSystemAlreadyExistsException` (Robolectric's font loader, when classes share a JVM), or `PlaybackNetworkRetryTest` missing its `setVideoURI` (it can empty the main looper just before the work is queued). Check that a failure is one of these, then run its class again alone.

### Test Reports
- **HTML Report**: `Video/build/reports/tests/testNoamazonDebugUnitTest/index.html`
- **JUnit XML Results**: `Video/build/test-results/testNoamazonDebugUnitTest/`

---

## Running Specific Tests

Run a single test class:

```bash
./gradlew testNoamazonDebugUnitTest \
  --tests 'com.archos.mediacenter.video.player.TrackSelectionTest'
```

Run a specific test method:

```bash
./gradlew testNoamazonDebugUnitTest \
  --tests 'com.archos.mediacenter.video.player.TrackSelectionTest.testCsvTrackSelectionSuite'
```

---

## Existing Tests

### 1. Audio Track Selection Policy (`AudioTrackSelectionPolicyTest`)

**Class**: `com.archos.mediacenter.video.player.AudioTrackSelectionPolicyTest`

Dedicated specification unit tests verifying all rules and tie-breakers in [`AUDIO_TRACK_SELECTION.md`](AUDIO_TRACK_SELECTION.md):
- **Preservation of User Choices**: Valid saved audio track index is retained and not overwritten.
- **Selection Triggers**: Unset (-1), out-of-bounds, or unsupported audio tracks trigger auto-selection.
- **Selection Precedence**: Prefer VO/Original Audio (`KEY_PREFER_ORIGINAL_AUDIO_TRACK`) -> Favorite Audio Language (`favAudioLang`) -> First Supported Track fallback.
- **VO Scraper Integration**: Matches scraped original language; skips undetermined (`und`) original language.
- **Tie-Breakers**: Respects container `default` disposition flags for both VO and favorite language; disambiguates Chinese audio title variants (Mandarin, Cantonese, Taiwan).
- **Unsupported Tracks**: Skips unsupported audio codecs even if the language matches.

### 2. Subtitle Track Selection Policy (`SubtitleTrackSelectionPolicyTest`)

**Class**: `com.archos.mediacenter.video.player.SubtitleTrackSelectionPolicyTest`

Dedicated specification unit tests verifying all rules and the complete decision table in [`SUBTITLES.md`](SUBTITLES.md):
- **Full Examples Table (Rows 1-10)**: Covers English native (full vs forced vs none), French native, foreign audio with full native subtitles, exact sidecar fallback (`dummy.srt` selection for native English audio over competing tagged sidecars), hide subtitles with forced tracks, and single-audio untagged forced tracks.
- **Audio Track Switching**: Changing audio track dynamically switches matching forced subtitles or disables them if none exists, without overriding manual or full subtitle selections.
- **Multi-Audio Untagged Forced Rejection**: Rejects untagged forced subtitles when multiple audio streams are present to prevent language mismatch.
- **Saved Subtitle Preservation**: Retains valid saved subtitle selection when the language at that index matches.
- **Full Subtitle Fallback**: Never falls back to a forced track when full subtitles are requested; falls back to English full subtitle when foreign audio has no native subtitle match.
- **Tie-Breakers**: Respects container `default` disposition and Chinese subtitle title variants (Simplified vs Traditional).

### 3. Data-Driven Track Selection Regression Suite (`TrackSelectionTest`)

**Class**: `com.archos.mediacenter.video.player.TrackSelectionTest`

Data-driven regression runner evaluating curated representative fixtures in `track_selection_tests.csv`. Additional fixtures from real-world media files can be generated and appended using `ffprobe_track_selection_to_csv.sh`. Failures are explicitly reported with row numbers if any malformed rows are encountered.

### 4. Playback Resume Policy (`PlaybackResumePolicyTest`)

**Class**: `com.archos.mediacenter.video.player.PlaybackResumePolicyTest`

Verifies resume bookmarking logic, lifecycle checkpoints vs database state, external resume intents, and "Start from beginning" overrides.

### 5. External Resume Intent Parsing (`ExternalResumeIntentTest`)

**Class**: `com.archos.mediacenter.video.player.ExternalResumeIntentTest`

Verifies intent extra extraction for external video playback launches (position priority, timestamp bounds, redaction in logs).

### 6. Image Transformations (`FidelityTransformationTest`)

**Class**: `com.archos.mediacenter.video.picasso.FidelityTransformationTest`

Verifies Picasso image cropping, aspect ratio preservation, and dimension clamping.

### 7. Sort Order Resolution (`SortUtilsTest`)

**Class**: `com.archos.mediacenter.video.utils.SortUtilsTest`

Verifies dynamic sort clause rewriting across all scopes (`MOVIE`, `SHOW`, `COLLECTION`, `VIDEO_VIEW`) based on the "Ignore initial articles when sorting" setting (`sort_ignore_articles`):
- `VIDEO_VIEW`: verifies null-safe `COALESCE(NULLIF(sort_name, ''), name)` expression for unscraped/mixed media queries when enabled, and raw `name` when disabled.
- Compound search and alpha clauses (e.g. season/episode order preservations).
- The sort by watch count (`SortOrder.WATCH_COUNT`, built by the sort menus as `IFNULL(Archos_watchCount, 0) DESC|ASC, name COLLATE LOCALIZED`): the count column is never rewritten, and only the `name` tie-break follows the "Ignore initial articles" setting, in the `VIDEO_VIEW` and `MOVIE` scopes. The class has no `sdk` in its `@Config`, so Robolectric picks its default SDK, which needs a matching JDK.

### 8. Folder Shuffle Order (`FolderShuffleTest`)

**Class**: `com.archos.mediacenter.video.browser.filebrowsing.FolderShuffleTest`

Verifies the display order behind the folder browser's Shuffle button and Shuffle history (`FolderShuffle`):
- the sort order is kept until a shuffle, a shuffle shows every file once, and every press changes the shown order (even with 2 or 3 files);
- every press also changes the order when the keys come back through `setKeys` and a copy of the shuffle orders them (what the library pages do, see `ShuffledCursorTest`);
- a shuffle gives the same order on every rebuild and whatever the sort order of the input, and removing a file keeps the others in order;
- the history keeps the last 3 shuffles newest first; bringing one back swaps it with the current shuffle, and going back to the sort order keeps the shuffle in the history;
- the state saved for configuration changes restores the order and the history, and malformed state falls back to the sort order.

### 9. Likes and Categories Store (`VideoTagsDbTest`)

**Class**: `com.archos.mediacenter.video.utils.VideoTagsDbTest` (Robolectric, `@Config(sdk = 33)`)

Verifies `VideoTagsDb`, the `video_tags_db` behind the details page's Like / Edit categories buttons and the filter drawer of the library and folder pages:
- liking and unliking a video, category names trimmed and matched without case, categories sorted with the most videos first, then by name (everywhere they are listed);
- a category is removed with its last video;
- `findPaths` (the category filter): no filter returns every liked or categorized video, several categories match only the videos in every one of them (a category chosen twice counts once), "Liked only" narrows, an unknown or deleted category matches nothing; `findCategorizedPaths` (what "Uncategorized videos" leaves out) returns each video in a category once, not the liked-only ones;
- several videos together (`addToCategory` / `removeFromCategory` with a collection, for the selection bar): adding follows the links, clears the user's unticks and makes the tags a rule had made the user's; removing remembers the unticks, leaves the other videos alone and deletes a category left without videos; `getVideoCounts` counts the given videos per category, also for more paths than old SQLite takes arguments (999);
- tags survive closing and reopening the database (as done before a library import);
- `CategoryAutoTagger.syncPaths` puts the videos whose file name contains a category name (in any form of its words: "Course" takes `Courses_Intro`) in that category; a category the user took off a video is not given back (ticking it again undoes that); a removed category forgets those exclusions; matches for deleted categories are dropped;
- strings attached to a category (Category settings): they give it to the files containing them anywhere, except where the user took it off; duplicates (once folded), blank strings and unknown categories are refused; removing a string takes the category back only from the videos that string alone gave it to (videos ticked by hand, matched by the name or by another string keep it), without remembering an untick, and a category left without videos is removed with its strings;
- a version 1 database and a version 2 database are upgraded (exclusions table, strings table and `by_rule` added; existing likes, categories and exclusions kept, and existing tags count as the user's);
- the Category settings screen's data: video counts per category, and deleting a category removes it from every video, drops its exclusions and strings and stops the file name rule;
- links between categories (version 6 of the file): a one-way link adds the linked category to the videos already in the first one (`link` returns how many) and to every video added to it later, not the other way round; a two-way link adds both ways, and `setTwoWay` / `unlink` change or remove it; links are followed on (X→Y→Z) and a cycle ends; one category or a missing one can't be linked; a video added to a category by a file name rule gets the linked ones too (the count stays the rule's), and they stay when the string goes; a category the user took off a video is not given back by a link, until the user adds the category linked from; a tag a rule made that a link also gives counts as the user's; links go with a deleted category or one left without videos, and a new category of the same name is not linked;
- renaming a category: another category's name and blank names are refused, its own name in another case is not; it keeps its id, videos, strings and links; `CategoryAutoTagger.renameCategory` keeps every video (the old name's ones as the user's, so a string going leaves them) and gives the category to the files matching the new name, except the ones with one of its except strings;
- regular expressions and except strings (Category settings): a regular expression is trimmed, never folded (its `.` is any character, unlike a plain string's), refused when invalid, blank or already attached (without case), and tags the files it matches; an except string keeps the category off the files containing it whatever gives it (name, strings, regular expressions), and a text is attached once, whether it gives or keeps off; attaching an except string takes the category back only from the videos a rule gave it to (ticked ones keep it), detaching one gives it back to the files it was keeping it from; a link still adds a category to a file one of its except strings matches;
- a version 5 database is upgraded: its likes, tags, player, libraries and strings kept (as plain strings giving the category), links and the new kinds of strings available;
- libraries (version 4 of the file): sorted by name, names unique without case and trimmed, blank refused; renaming (also to another case of its own name, not to another library's name); locations kept in the order they were added, stored the way the media library writes paths (credentials and trailing slash dropped, a `file://` URI turned into a path), added once whatever the way they are written, shared between libraries, counted per library; deleting a library removes its locations but not the likes and categories, and frees its name; a version 3 database is upgraded with its tags, likes and strings kept; libraries survive closing and reopening the database.

### 10. Category Name Matching (`CategoryNameMatcherTest`)

**Class**: `com.archos.mediacenter.video.utils.CategoryNameMatcherTest`

Verifies `CategoryNameMatcher`, which decides which file names a category takes automatically: whole words only, whatever the separator (`_ - .` or space, so "Claude Code" matches `Claude_Code_Basics`), "Git" not matching "digital", case ignored (also outside ASCII), folder names ignored, blank names never matching. Words match in any of their English forms through `stem` (Porter's steps 1a, 1b, 1c and 5a, never under 3 letters): sit/sits/sitting, code/coding, course/courses, study/studies, movie/movies, tie/ties, play/played, while "sit" still doesn't match "visit", "site" or "situation", and short words ("his", "use"), words with digits and non-ASCII words stay as they are. Also `nameContains`, the live search of the Edit categories dialog and of the Category settings screen: case-insensitive substring of the name, separators counting as spaces ("claude co" finds "Claude Code"), other forms of whole words ("sitting" finds "Sit"), a blank query showing every category. And `containsString` / `fold`, for the strings attached to a category: anywhere in the file name, even inside a word, runs of `_ . -` and spaces folded to one space, other characters kept ("C#" doesn't match "C"), folders ignored, blank strings never matching. And the regular expressions attached to a category: `compileRegex` refuses invalid and blank ones; `regexMatches` finds them anywhere in the file name without case (also outside ASCII), `^` anchoring them to its start, folders ignored; a remote file name is read percent-decoded (`displayFileName`: a `+` stays a plus, a bad escape leaves it as it is, a local path is never decoded); and one that takes longer than `REGEX_TIMEOUT_MS` on a name (catastrophic backtracking) doesn't match it.

### 11. Watch Count Rule (`WatchCountTrackerTest`)

**Class**: `com.archos.mediacenter.video.player.WatchCountTrackerTest` (plain JUnit)

Verifies `WatchCountTracker`, which `PlayerService` asks whether a playback is worth one more watch of the video (`Archos_watchCount`). The rule: every playback the user starts counts once, as soon as the video plays, whatever its length or how long it is played; nothing counts before it plays. A playback that started by itself (`reset(false)`: the next video of a playlist or folder, a repeat) never counts. Playing again after a pause, or a second play notification, is the same playback and adds nothing, and `reset` starts a new one. How the count is stored is covered by `IndexHelperWatchCountTest` in MediaLib.

### 12. Library Locations (`LibraryLocationsTest`)

**Class**: `com.archos.mediacenter.video.utils.LibraryLocationsTest` (Robolectric, `@Config(sdk = 33)`, for its in-memory SQLite)

Verifies `LibraryLocations`, how the locations of a library find their videos in the media library. `normalize` writes a location the way the media library writes paths: a device folder as a path without trailing slash (a `file://` URI is decoded, a `+` stays a plus, a bad escape is left alone), a network folder as its URI without `user:password@` and trailing slash (an `@` in the path is not credentials, percent-encoding is kept), blank as "". `selection` builds the where clause, with one `substr(_data, 1, N) = ?` per distinct location (credentials or slashes making two spellings of one location count once), and "0" for none. The clause is run on a real SQLite table: `/Movies` does not take `/MoviesOld` or `/Movies.mkv`, subfolders are included, several locations (even nested) list each video once, `%` and `_` in a path are no wildcards (a network path is percent-encoded), the comparison keeps the case, and a name with a character outside the basic plane is measured in characters like SQLite does. `contains` tells whether a video's path is in a location or one of its subfolders (what a category pill of the details page uses to find the library to open): not a sibling folder with the same start, not the folder itself, with the location compared as `normalize` writes it, never for a blank location or no path.

### 13. Shuffled Video Lists (`ShuffledCursorTest`)

**Class**: `com.archos.mediacenter.video.browser.BrowserByIndexedVideos.ShuffledCursorTest` (Robolectric, `@Config(sdk = 30)`)

Verifies `ShuffledCursor`, which the loader of the library pages returns so the videos show in the order of a shuffle. In the sort order the rows are those of the query, in its order; a shuffle shows every video once, in the same order on every load, and moving through the list (first, last, previous, any position) follows that order. A shuffled list is a copy in memory: moving through it never moves through the database cursor it came from (each random move there runs the query again, which made a shuffled library lag), and the values of every column type (null, integer, float, text, blob) are kept. The keys handed back to the page stay in the sort order, closing the list closes the database cursor, and an observer registered on the list is registered on that cursor, so the page still reloads when the library changes. An order the page has by itself (`ids`, e.g. the most similar first) takes the place of the one of the query, the rows without a place coming last, and a shuffle starts from it.

---

### 14. Filter Drawer State (`VideoTagsFilterTest`)

**Class**: `com.archos.mediacenter.video.utils.VideoTagsFilterTest` (Robolectric, `@Config(sdk = 33)`)

Verifies `VideoTagsFilter`, what the filter drawer of the library, folder, similar and suggested videos pages (`VideoTagsFilterDrawer`) keeps. Choosing a category leaves the uncategorized videos and showing the uncategorized ones leaves the categories, Clear turns everything off, and the likes alone need no file name rule (`usesCategories`). The filter goes through a bundle (the page's state, and the arguments of a subfolder's page) with its categories in the order they were chosen, and a copy is a filter of its own. Deleted categories leave it (`retainExisting`). The subtitle (`summary`) names the categories in the order chosen joined by " + ", after "Liked only", or "Uncategorized videos", and is null with no filter. The matcher keeps the videos in every chosen category, the liked ones among them with Liked only, the uncategorized ones (liked too with Liked only), and never a file the media library doesn't have. With no library video at all, the loader selection matches nothing (`_id IN (-1)`). The days added to the library (`setAdded`, library pages only) include the first and the last one in the device's time zone, also when the clocks change that day; they combine with the likes, categories and uncategorized videos, go through the bundle and a copy, show in the subtitle, and Clear turns them off.

The drawer's views have no unit test; check on a device: the panel is 440dp wide (at most 90% of the screen), a tap on a pill toggles it, and a long press opens that category's settings dialog alone over the page (`VideoCategoryDialogActivity`). Closing it, or deleting the category after its confirmation, goes back to the open drawer with the change shown, and leaving the app with the dialog open leaves no invisible screen behind. In a library, "Added to the library" opens a calendar; rotating the device with it open keeps it, and the days chosen then still apply.

### 15. Range of a Multiple Selection (`RangeSelectionTest`)

**Class**: `com.archos.mediacenter.video.browser.tools.RangeSelectionTest` (plain JUnit)

Verifies `RangeSelection`, the range toggle of the selection bar. While it is off, taps only tick. Turned on, the video ticked last is the first of the range and a tap ticks everything up to it, forwards or backwards; with nothing ticked, or after that video was unticked, the first tap starts the range. Another tap moves the end, what was ticked before the range stays ticked, and a second range (toggle off, tick, toggle on) keeps the first. Folders are neither ticked nor an end. The first video is remembered by its path: once the list is in another order, the next tap starts a new range.

The bar itself (`MultipleSelectionManager`) and the categories dialog (`EditCategoriesDialog`) have no unit test; check on a device, in a local folder, a network folder and a library, with test files only for the watched marks:
- a long press on a video starts the selection with it ticked; on a subfolder, and on a video of another list (All videos), it still opens the menu;
- the range works in the order shown, also shuffled; Select all ticks the videos the filter leaves and no subfolder, and stays usable with thousands of them ("Loading…" shows in the bar while the dialog is prepared);
- the dialog of several videos: `n/m` on the pills only some have, a tap gives the category to all, the next one takes it off all; videos not in the library are only added by the first change; OK then ends the selection and a filtered list is updated;
- a long press on a pill of the dialog, or on a category of the details page, opens its settings, and a new name shows in the page and in the open dialog afterwards;
- rotation and Home with the dialog open: no crash and no leaked window in logcat;
- the page of a category's suggested videos has Approve and Deny in the bar, no other page does;
- there is no Delete in the bar (a video is deleted from its details page), and marking as watched does not block the list.

### 16. New Videos of Indexed Folders (`NewVideosTrackerTest`)

**Class**: `com.archos.mediacenter.video.browser.filebrowsing.network.NewVideosTrackerTest` (plain JUnit)

Verifies `NewVideosTracker`, which decides when the page of a network folder has it scanned for videos that are not in the library: only for an indexed folder, once per video, and not while a scan runs (the request is put off, not lost). The scan itself is in MediaLib (`NetworkScannerServiceVideoTest`). On a device: copy a video into an indexed share and open its folder; it joins the library without pressing Rescan, opening the folder again scans nothing, and neither does a folder that is not indexed.

### 17. App Lock (`applock/*Test`)

Robolectric, with a plain `Application` instead of `CustomApplication`, which has a guard of its own.

- `LockRangeTest`: a time range locks from its first minute until its last, on its days only; one that crosses midnight belongs to the day it starts on; the same time twice is 24 hours; a range tapped through stays open until its end and locks the next time; the end keeps its time on the clock when the clocks change.
- `AppLockTest`: the lock ends with the last of the timed lock and the ranges in force; the last tap opens only those, so a range that starts later locks; the taps survive a restart, go on when one lock takes over from another without a gap, and start from zero once the app was open; the taps required stay within 100 and 100,000.
- `AppLockGuardTest`: the lock screen covers an activity shown while locked, or on screen when a lock starts (timed or from the schedule); a picture-in-picture window is closed; nothing happens while open.
- `AppLockActivityTest`: the count on the button, closing on the last tap and at the end of the lock, Back.
- `AppLockSettingsActivityTest`: the bounds of the taps, a range needs a day, and what locks at once (Lock now, a range that covers now) asks first.
- `LockTextsTest`: days, times and numbers as they are written.

On a device: a lock that starts during a video stops it, full screen, in picture-in-picture and in the floating player, and the position is kept; a video opened from another app shows the lock screen; the taps are still there after a force stop.

### 18. Recommended Videos (`recommendations/*Test`)

- `RecommendationIndexTest` (plain JUnit): the order of the recommended videos. A rare category counts more than a common one; names match without categories, in any form of a word, whatever its number, extension or encoding; a weight of 0 leaves its part out, and all at 0 recommend nothing; the watching habits order videos that are alike but bring no other; unwatched videos come before better watched ones; equal matches keep their order, another one for each video; a video is never recommended for itself; the categories used are the ones the video has now.
- `VideoGroupsTest` (plain JUnit): the k-means behind the habits. A group never mixes subjects, the same videos stay together and always give the same groups, a video without categories nor words is in none.
- `RecommendationsTest` (Robolectric, on the real schemas of `media.db` and `video_tags_db`): hidden videos take no place, a new category of the video itself counts at once and a video or tag added once the index is updated (`update`, after each list), a video watched in any way (last played, watch count, marked as seen) comes last, the settings and their defaults; the index is not made before the main thread is idle, and a row asked again for its video goes on with the list on its way.
- `VideoPagesTest` (Robolectric, the real pages and databases): the pages on `BrowserWithTagsFilter`. The similar videos come the most similar first until another order is chosen, at most 200, and the filter looks for similar ones in the whole library; a library page is filtered, tells that nothing matches each time that is so, is shuffled and selected. The suggested videos of a category are in section 19.
- `RecommendedVideosRowTest` (Robolectric): a swipe on the row never turns the details page to the next video, at either end.
- `VideoTagsDbTest` also covers what it reads: `getCategoryIds` over several parts, `getTagsState`.

On a device: the row under the categories scrolls sideways without turning to the next video, and stays where it was on the way back from one of its videos; the "Similar videos" button opens the page with the same videos first, which has the view modes, sort menu, shuffle, selection and filter drawer of a library page; a change of category or of a slider changes both; 0 videos hides the row, not the button; neither is there when the page is opened from the player.

### 19. Category Suggestions (`recommendations/*Test`, `utils/VideoTagsDbTest`)

The method and its results are in `CATEGORY_SUGGESTIONS.md`.

- `VideoLikenessTest` (plain JUnit): each clue alone finds the right videos; the same intro or outro is found at another moment, the middle only at the same one; black pictures and a look that many videos have tell nothing; thumbnails that show the same, by the values of the model.
- `LabelSpreadingTest` (plain JUnit): the spreading gives values worked out by hand, reaches a neighbour's neighbour, never suggests a category the video has nor counts it for itself, and moves up the ones that go with it; a refused category is less likely for the videos like that one and, slightly, everywhere, and the other ones stay as they are.
- `CategoryLikenessTest` (plain JUnit): the videos most like the ones of a category have the most, a refused video takes from the ones like it, a category without videos is like none, and all of a large one counts, not only its first videos.
- `SuggestionGroupsTest` (plain JUnit): groups share their first suggestion and are always the same; none is bigger than asked for, a big one is cut in about equal parts around its surest videos, each video is in exactly one.
- `ScreenshotTimesTest`, `ScreenshotsTest`, `SavedScreenshotsTest`: the 9 moments, also of short videos and without a duration; each video gets its screenshots once, a next time goes on from there, a video that can't be read or ends the process twice is left alone and the ones next to it are not, nothing is marked while a share or folder is gone, and the rest is for later once several fail in a row.
- `SoundsTest`, `ValueTableTest` (plain JUnit): what is kept of a sound doesn't depend on its volume nor on quiet moments, a video without sound is known as that; the same values are alike, what the whole library has tells nothing, a video without values is like no other.
- `PictureModelTest` (Robolectric): a thumbnail made small as a whole, its colours and how the values are kept; where the model can't be opened, that is told. LiteRT doesn't run in unit tests: a stand-in is used elsewhere, and what the model sees is measured by `CategorySuggestionsAccuracyTest`.
- `FileSourceTest` (Robolectric): a file is only opened again to go back; a path on the device is not a URL.
- `ScreenshotsJobTest` (Robolectric, with stand-ins for the native reader of the sound and for the model): it looks at the thumbnails there are, one made later has its turn then, and without a working model the videos are read all the same; when it runs, which videos it takes and in which order, that it waits during playback, goes on seconds after a video that hangs, by a deadline, but an hour later if the server gave nothing before; which folder is missing on the way to a video; and that the newest videos are read on battery too (`NewVideosJob`), only 200 of them, each time the library changed, or once the network is back if it was cut off.
- `PictureEdgesTest` (Robolectric, real pictures): what a picture looks like, whatever its size and brightness; blank pictures; unreadable files.
- `RecordFileTest`, `SavedLinksTest`, `SavedPicturesTest`, `ParallelTest` (plain JUnit): what is kept in files gives the same as working everything out, also when the end of a file is cut off; only what is new is worked out, and everything once 1% changed.
- `CategorySuggestionsTest` (Robolectric, on the real schemas): videos without categories, with some and with many, refused ones, hidden videos, the videos for one category (the most alike first, only the ones the page keeps, and still there after many refusals; automatic ones are no example), changes taken into account, thumbnails, screenshots and sounds a thousand at a time; automatic categories only for videos without any, only the surest, and after the file name rules, not spreading, not given again once removed, and nothing done when nothing changed; the pills of the details page.
- `CategorySuggestionsActivityTest` (Robolectric): the lists, the size of the groups, ticking, giving a category, the other suggestions staying after that (also after "Other…", and without the ones a link gave), the x of one suggestion, "Not these", the switch, Keep and Remove, and Undo.
- `VideoPagesTest` (Robolectric): the suggested videos of one category. Approving or denying one, or several with the selection bar, takes them off the page and is told, Undo brings them back in their place, what is found after a decision comes at the end, and the page says so once nothing is left.
- `VideoTagsDbTest`: automatic categories next to the user's and the rules', through links too; what is taken back is exactly what was there.
- `CategorySuggestionsAccuracyTest`: how often the suggestions are right on a real library. Skipped unless a folder is given; its input is personal, never commit it, and it prints totals only:

```bash
./gradlew testNoamazonDebugUnitTest --tests '*CategorySuggestionsAccuracyTest' -i -Dnova.test.suggestionsLibrary=/absolute/path/to/folder
```

The folder has `media.db`, `video_tags_db` and `app_image_thumbs/` from the archives of `build-apk.sh --backup`, in `earlier/`, if any, older `video_tags_db` files of the same library, and if there are any, the files `seen`, `screenshots` and `sounds` in `files/category_suggestions/` of the app (`run-as`, debug builds).

On a device: the first opening of the page shows its progress; giving a category to a group, refusing one with its x, on both pages, and Undo leave the tags as they were; the thumbnails, the screenshots and the sound go on while it charges, stop when it is unplugged and go on a minute or two after that (`adb shell dumpsys battery unplug`, `reset`; the file `sounds` grows), and with the screen off they go on seconds after a video that hangs (`giveUp` in the log); a long press on a video opens its details page, which has the pills; both orientations. The page of one category (its settings, "Suggested videos"), on a new category with one or two videos: approve and deny some, one at a time and with a selection, new ones come at the end seconds later; Undo; the buttons in every view mode.

## CLI Track Selection Extraction Tool

A standalone CLI script is provided to inspect video files using `ffprobe` and `jq`, evaluate Nova's selection rules, and optionally append the generated test case to `track_selection_tests.csv`.

**Location**: `Video/src/test/tools/ffprobe_track_selection_to_csv.sh`

### Usage

```bash
./Video/src/test/tools/ffprobe_track_selection_to_csv.sh [OPTIONS] VIDEO_FILE [CSV_FILE]
```

### Available Options

| Option | Description | Default |
|---|---|---|
| `--fav-sub-lang <LANG>` | Preferred subtitle language code (e.g. `en`, `fr`, `ja`, `zh`) | `en` |
| `--fav-audio-lang <LANG>` | Preferred audio language code (e.g. `en`, `fr`, `es`) | `en` |
| `--ui-lang <LOCALE>` | System / UI locale code (e.g. `en`, `fr`, `es`) | `en` |
| `--prefer-vo`, `--prefer-original-audio` | Enable prefer original audio (VO) track setting | `false` |
| `--vo-lang <LANG>`, `--original-audio-lang <LANG>` | Scraper original/VO audio language (e.g. `de`, `is`, `ja`, `fr`) | Auto from container or empty |
| `--sub <FILE>` | Add external sidecar subtitle file (can be repeated) | Auto-discovered from directory |
| `--hide-subtitles`, `--no-subtitles-apart-forced` | Enable "Hide subtitles by default / Forced only" | `false` |
| `--name <NAME>` | Name / description for the test case | Video basename |
| `--append` | Append generated test case directly to CSV file | `false` |
| `--json-out <FILE>` | Save raw ffprobe stream JSON to file | Temporary file |

### Examples

#### 1. German Series with External English and German Subtitles (`Deutschland 83`):
Evaluates original German audio (`de`) with French UI locale and subtitle preference (`fr`). Since no French subtitle exists, it falls back to the external English full subtitle:
```bash
./Video/src/test/tools/ffprobe_track_selection_to_csv.sh \
  --append \
  --prefer-vo \
  --vo-lang de \
  --fav-sub-lang fr \
  --ui-lang fr \
  --sub Deutschland-S01E01-Quantum_Jump-1080p-AVC-AC3-5.1.eng.srt \
  --sub Deutschland-S01E01-Quantum_Jump-1080p-AVC-AC3-5.1.ger.srt \
  Deutschland-S01E01-Quantum_Jump-1080p-AVC-AC3-5.1-short.mkv
```

#### 2. Icelandic Drama with Embedded French & Icelandic Audio and French Subtitles (`Trapped`):
Prefers the original Icelandic audio (`is`) over the default French dub, triggering automatic selection of French full subtitles for the French UI user:
```bash
./Video/src/test/tools/ffprobe_track_selection_to_csv.sh \
  --append \
  --prefer-vo \
  --vo-lang is \
  --fav-sub-lang fr \
  --ui-lang fr \
  Trapped_\(2015\)-S01E01-Episode_1-1080p-AVC-EAC3-5.1-short.mkv
```

#### 3. Anime with Japanese VO Preference and English Subtitles:
```bash
./Video/src/test/tools/ffprobe_track_selection_to_csv.sh \
  --append \
  --name "Anime Japanese VO with English Subtitles" \
  --prefer-vo \
  --vo-lang ja \
  --fav-audio-lang en \
  --fav-sub-lang en \
  --ui-lang en \
  anime_episode.mkv
```

#### 4. Forced-Only Subtitle Selection:
```bash
./Video/src/test/tools/ffprobe_track_selection_to_csv.sh \
  --no-subtitles-apart-forced \
  --fav-audio-lang fr \
  --fav-sub-lang fr \
  --ui-lang fr \
  movie.mkv
```

---

## CSV Fixture Format (`track_selection_tests.csv`)

Rows in `Video/src/test/resources/track_selection_tests.csv` follow the format:

```text
name,audioTracks,subtitleTracks,uiLocale,favAudioLang,favSubLang,hideSubtitles,preferOriginalAudio,originalAudioLang,expectedAudioTrack,expectedSubtitleTrack
```

- **Audio Track Syntax**: `name;lang;format;disposition;supported|...`
  - `disposition`: Bitmask (`1` = Default, `4` = Original/VO, `64` = Forced, `128` = Hearing Impaired)
- **Subtitle Track Syntax**: `name;lang;path;disposition;isGfx;format|...`
  - `disposition`: Bitmask (`1` = Default, `64` = Forced, `128` = Hearing Impaired)
  - `path`: Non-empty if external subtitle file
- **`expectedAudioTrack`**: 0-based index of selected audio track.
- **`expectedSubtitleTrack`**: 0-based index of selected subtitle track, or `-1` for no subtitles.

---

## FileCoreLibrary: Remote Transfer Speed Test (`SpeedTestTransferTest`)

**Class**: `com.archos.filecorelibrary.SpeedTestTransferTest` (module `FileCoreLibrary`)

An opt-in, real-network diagnostic host test that benchmarks download throughput across all remote-file implementations Nova ships — jcifs-ng, smbj, sftp (jsch), sshj, webdav and webdavs — through Nova's actual local httpproxy (`StreamOverHttp`, the same class `SmbProxy` uses to feed the player). It is not a real unit test: it opens real connections to real servers, so it is skipped by default and must never run in CI.

### Why it's opt-in

The test is skipped only when `nova.test.speedtestCsv` is absent. If explicitly
configured, a missing, empty or malformed CSV fails. A failed transfer or integrity
check fails the test rather than merely printing an error row.

### CSV input format

One `url,user,password[,expectedBytes[,sha256]]` row per line (simple comma-separated fields; embedded commas are unsupported). Blank lines and lines starting with `#` are ignored. The scheme of each URL selects the implementation under test:

```text
smb://host/share/path/file      -> jcifs-ng
smbj://host/share/path/file     -> smbj
sftp://host/path/file           -> sftp (jsch)
sshj://host/path/file           -> sshj
webdav://host/path/file         -> webdav (http)
webdavs://host/path/file        -> webdav (https)
```

List the same file twice, once under `smb://` and once under `smbj://` (or `sftp://` / `sshj://`), to compare the two implementations of a given protocol head to head against the same server.

**The CSV must never be committed** — it contains real server addresses and credentials. Keep it outside the repository (e.g. `/absolute/path/to/servers.csv`).

### Running the test

Run from the `Video` directory (`FileCoreLibrary` has no `gradlew` of its own; it's included as a subproject of `Video/settings.gradle`):

```bash
cd Video
./gradlew :FileCoreLibrary:testDebugUnitTest --tests "*SpeedTestTransferTest" \
    -Dnova.test.speedtestCsv=/absolute/path/to/servers.csv
```

Output identifies each CSV row by index and scheme, with bytes, elapsed seconds,
MiB/s, actual backend and cleanup counters. It does not print URLs or credentials
in result summaries; backend logs may still contain sensitive information.
The full-transfer byte count must match `expectedBytes`, or Content-Length if no independent
length is supplied. Prefix sampling still checks file-length metadata and the requested
sample count; a CSV full-file hash requires a full transfer. Supply a 64-character SHA-256 to check content as well as length.
A stream without Content-Length requires an explicit expected size.

### Comparing upstream buffer sizes (host only)

The optional `-Dnova.test.speedtestUpstreamBufferBytes` property sets the proxy's
`BufferedInputStream` size for every CSV row. It defaults to **81920 bytes (80 KiB)**,
matching the general-purpose proxy default. Production playback uses up to 1 MiB for
the primary jcifs stream; this benchmark uses its explicit size for every backend so
comparisons remain controlled. The HTTP client buffer stays at 256 KiB and the proxy's
socket-write buffer stays at 8 KiB. This override does not change the app's settings.
See [buffer.md](../buffer.md) for the complete playback and buffering architecture.

From the `Video` directory, compare 80 KiB and 1 MiB with the same dependency and CSV:

```bash
for size in 81920 1048576; do
    ./gradlew :FileCoreLibrary:testDebugUnitTest --rerun-tasks --tests '*SpeedTestTransferTest' \
        -Dnova.test.speedtestCsv=/absolute/path/to/servers.csv \
        -Dnova.test.speedtestUpstreamBufferBytes="$size"
done
```

For the jcifs-ng comparison, select the dependency in `FileCoreLibrary/build.gradle`:

| Version | Multicredit | Read-ahead |
| --- | --- | --- |
| `v2.1.11-upstream` | No | No |
| `v2.1.11-nova7` | Yes | No |
| `v2.1.11-nova8` | Yes | Yes |

Use `smb://` for jcifs-ng and `smbj://` for the smbj reference. First compare buffer sizes
with nova7 to measure the benefit of larger caller reads. Then hold the upstream buffer
at 1 MiB while comparing nova7 and nova8 to assess the additional benefit of read-ahead.
The buffer size is a caller-side setting; negotiated server limits and library behavior
can change actual SMB request sizes.

Repeat runs with the same file and network conditions, reversing the comparison order
to reduce cache/order bias. Compare transferred byte counts as well as throughput, and
inspect warnings and failed rows: this diagnostic does not assert the expected file
length or verify a checksum, so a passing Gradle test alone does not establish transfer
integrity. Host measurements also need confirmation on the target Android device before
changing production settings.

### Test Reports
- **HTML Report**: `FileCoreLibrary/build/reports/tests/testDebugUnitTest/index.html`
- **JUnit XML Results**: `FileCoreLibrary/build/test-results/testDebugUnitTest/`

### Running on a real device

The host test above runs on Robolectric, i.e. the development machine's JVM and JCE providers —
useful for correctness, but meaningless for on-device performance questions (e.g. whether
Conscrypt/ARM crypto extensions actually speed up SFTP/SMB transfers on a given SoC), since the
host JVM never touches the device's ART runtime, Conscrypt provider or network stack.

**Class**: `com.archos.filecorelibrary.SpeedTestTransferTest` (module `FileCoreLibrary`,
`androidTest/java` source set) — an on-device instrumented counterpart of the host test, same
CSV format and scheme-to-implementation mapping. It only builds/installs `FileCoreLibrary` plus
the androidx.test runner as a small instrumentation APK (`com.archos.filecorelibrary.test`), not
the full Nova app (no `Video` assemble required).

Build the androidTest APK:

```bash
cd Video
./gradlew :FileCoreLibrary:assembleDebugAndroidTest
```

`./gradlew :FileCoreLibrary:connectedDebugAndroidTest` (with a Gradle-level `--tests` filter or
`-Pandroid.testInstrumentationRunnerArguments...`) does **not** work for this test: `--tests` is
not a valid flag for `connectedDebugAndroidTest` (that's a JVM `test`-task-only option), and
instrumented tests don't inherit `-D` JVM system properties either way. Instead, install the APK
and drive it directly with `adb shell am instrument`, passing the CSV path as an `-e` runner
argument:

```bash
# Install the self-instrumenting test APK
adb install -r -t FileCoreLibrary/build/outputs/apk/androidTest/debug/FileCoreLibrary-debug-androidTest.apk

# Seed the CSV into the test package's private data dir (NOT /sdcard/Android/data/<pkg>/ -
# scoped storage rejects reads there even after chmod on some API levels/devices). run-as writes
# it as the app's own UID so it's guaranteed readable by the test process.
adb push /absolute/path/to/servers.csv /sdcard/Download/servers.csv
adb shell "cat /sdcard/Download/servers.csv | run-as com.archos.filecorelibrary.test sh -c 'mkdir -p files && cat > files/servers.csv'"

# Run just SpeedTestTransferTest
adb shell am instrument -w -r \
  -e class com.archos.filecorelibrary.SpeedTestTransferTest \
  -e speedtestCsv /data/user/0/com.archos.filecorelibrary.test/files/servers.csv \
  com.archos.filecorelibrary.test/androidx.test.runner.AndroidJUnitRunner
```

This requires a connected/authorized device (`adb devices`). `compareTransferRates` output
(`System.out.println`) is not shown by `am instrument` — read it from logcat after the run:

```bash
adb logcat -d -s System.out
```

The device benchmark accepts `-e speedtestUpstreamBufferBytes SIZE`, with the same
81920-byte default as the host diagnostic. After installing and seeding the CSV,
compare candidate sizes without rebuilding the APK:

```bash
for size in 262144 524288 1048576; do
    adb shell am instrument -w -r \
        -e class com.archos.filecorelibrary.SpeedTestTransferTest \
        -e speedtestCsv /data/user/0/com.archos.filecorelibrary.test/files/servers.csv \
        -e speedtestUpstreamBufferBytes "$size" \
        com.archos.filecorelibrary.test/androidx.test.runner.AndroidJUnitRunner
done
adb logcat -d -s System.out
```

Each run prints its buffer sizes. Repeat in reverse order and compare complete byte
counts and warnings as well as MiB/s. This tests backend/proxy throughput on Android;
startup, seeking, stop/reopen, concurrent scraping, and AVOS memory/GC behavior still
require real playback checks.

Re-run after reinstalling the APK (e.g. after code changes): reinstalling wipes the app's private
data dir, so the `run-as ... cat > files/servers.csv` seeding step must be repeated.

#### Cleartext localhost networking

`StreamOverHttp` (the local httpproxy `compareTransferRates` drives requests through) serves
plaintext HTTP on `http://localhost:<port>`. A bare androidTest APK has no network security
config, so API 28+ blocks this by default with `Cleartext HTTP traffic to localhost not
permitted`. This is already handled by `FileCoreLibrary/androidTest/AndroidManifest.xml` +
`FileCoreLibrary/androidTest/res/xml/network_security_config_test.xml`, which permit cleartext
**only** to `localhost`/`127.0.0.1` (not a blanket allow) — scoped to the androidTest APK, the
main app manifest/config is untouched.

### Test Reports (on-device)
- **HTML Report**: `FileCoreLibrary/build/reports/androidTests/connected/debug/index.html`
- **JUnit XML Results**: `FileCoreLibrary/build/outputs/androidTest-results/connected/debug/`
  (only populated when run via `connectedDebugAndroidTest`; `am instrument` directly does not
  write these)


## Buffer policy, lifecycle and native descriptor checks

The host and Android transfer entrypoints share the same diagnostic implementation.
Use `-Dnova.test.NAME=VALUE` on the host and `-e NAME VALUE` with instrumentation:

| NAME | Default | Scope |
| --- | --- | --- |
| `speedtestUpstreamBufferBytes` | 81920 | Proxy refill, 1 byte–4 MiB; compare 65536, 81920, 131072, 262144, 524288, 1048576 |
| `speedtestSftpDepth` | 0 (existing 16) | JSch queue / SSHJ read-ahead argument; 1–64; conservative requests remain shallow |
| `speedtestRequestBytes` | 0 (no cap) | Cap caller reads up to 1 MiB; affects SSHJ request sizing, not JSch packet/window or SMBJ prefetch sizes |
| `speedtestSmbjAccess` | RANDOM | RANDOM, SEQUENTIAL or UNSPECIFIED; per-handle access hint |
| `speedtestSampleBytes` | 0 (whole file) | Read a prefix using a normal playback GET, then cancel; up to 256 MiB; reported as `kind=prefix` with a prefix SHA-256 |
| `speedtestRepeats` | 1 | Full transfers per row, up to 100 |
| `speedtestStressIterations` | 0 | Up to 1000 seek/stop/list/reconnect iterations after each full transfer |

Stress mode expects an unchanged, nonempty file and a listable parent directory.
It verifies range status/length/payload against direct reads, runs directory listing
concurrently, closes an active response, requires cleanup within 35 seconds and
retires SSH connections between iterations. Reconnect tests establish a new
connection on the next iteration. They do not simulate a stalled real server;
controlled stalled-backend tests run separately in `StreamOverHttpCancellationTest`.
Library timeouts can exceed the diagnostic cleanup deadline and cause a deliberate
failure. Server resource counts and network bytes need server or packet tracing;
stream counters alone cannot prove that a server processed asynchronous CLOSE.

```bash
# From Video: controlled host regressions, no real servers.
./gradlew :FileCoreLibrary:testDebugUnitTest \
    --tests '*ReadOptionsTest' --tests '*TransferDiagnosticTest' \
    --tests '*StreamOverHttp*Test' --tests '*SFTPSessionLifecycleTest' \
    --tests '*SshjStreamLifecycleTest'

# Opt-in server lifecycle exercise; retain your private CSV path.
./gradlew :FileCoreLibrary:testDebugUnitTest --tests '*SpeedTestTransferTest' \
    -Dnova.test.speedtestCsv=/absolute/path/to/servers.csv \
    -Dnova.test.speedtestUpstreamBufferBytes=1048576 \
    -Dnova.test.speedtestSftpDepth=16 \
    -Dnova.test.speedtestStressIterations=20

# Build device tests (requires native libraries in the usual libs locations).
./gradlew :FileCoreLibrary:assembleDebugAndroidTest :MediaLib:assembleDebugAndroidTest
```

Install the resulting test APKs using `adb install -r`. Then run the FileCore
controlled range/cancellation checks without a CSV:

```bash
adb shell am instrument -w -r \
    -e class com.archos.filecorelibrary.StreamOverHttpCancellationTest,com.archos.filecorelibrary.StreamOverHttpReadPolicyTest \
    com.archos.filecorelibrary.test/androidx.test.runner.AndroidJUnitRunner

adb shell am instrument -w -r \
    -e class com.archos.medialib.BufferDescriptorDeviceTest \
    com.archos.medialib.test/androidx.test.runner.AndroidJUnitRunner
```

MediaLib checks real asset offsets/bounds/closure and a pipe provider's sequential
HTTP fallback. Its native test is skipped unless `avosFixturePath` is supplied.
Provide a small, seekable, fast-start MP4 (under 16 MiB) inside the test app's private
files directory, and add `-e avosFixturePath /data/user/0/com.archos.medialib.test/files/fixture.mp4`.
The test embeds it between guard regions and exercises AVOS prepare/seek after
Java closes the descriptor, ordinary local-file input, and pipe preparation.
The APK must contain working AVOS libraries; native load failure fails the test.
For physical USB/SD or an actual provider, also pass `-e avosStorageUri content://...`
with read permission already granted to the test APK. Merely passing a URI does not
grant access. Native seek success is not a decoded-frame or high-bitrate playback
benchmark; validate those separately on target devices.


The diagnostic registers temporary credentials at the server root so metadata and
parent-directory requests use the same account as the file transfer. Proxy requests
use the actual encoded filename, avoiding unintended subtitle discovery. Credentials
are not persisted by the runner. Full and sampled transfers report SHA-256, allowing
comparison across protocols when CSV rows point to the same unchanged file.
