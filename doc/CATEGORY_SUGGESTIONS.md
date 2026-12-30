# Category suggestions

Phone and tablet only. The library videos that have no category, and the ones that may miss some, are suggested categories, from the ones of the videos most like them (`Video/src/main/java/com/archos/mediacenter/video/recommendations/`):

- **Suggested categories page** (`CategorySuggestionsActivity`, a button at the end of the filter drawer): the videos in small groups that are alike, some ticked; one tap gives a category to the ticked ones. They stay together for their other suggestions, until each one was given or refused; a category that came along through a link counts as given. A slider there sets how many videos a group has at most (2 to 50, 10 at first).
- **Details page** of a library video: up to 3 pills "+ name" under its own categories (`SuggestedCategoryPills`), not when opened from the player.
- **By itself**, off until the user turns it on at the top of that page.

On both pages each suggestion has an x that refuses it, and everything can be undone.

## Method

### 1. How alike two videos are (`VideoLikeness`)

`0.9 * (0.4 words + 0.09 pattern + 0.11 time + 0.125 beginning + 0.15 middle + 0.125 end) + 0.1 sound`, each from 0 to 1:

- **Words** of the file name: cosine of TF-IDF vectors, the ones "Similar videos" uses (`RecommendationIndex.words`).
- **Pattern** of the file: the same over the shape of the name (`IMG_2026` is `a_94`: runs of letters, runs of digits with their length; 14 characters), the extension, the resolution, the size (its power of 2).
- **Time** saved: `1 / (1 + hours between the two dates)`.
- **Pictures**: the thumbnail and 9 screenshots.
- **Sound** of parts of the video, see below. Unknown is 0, like a missing picture.

| Part | Screenshots (`ScreenshotTimes`) | Two videos are as alike as |
|---|---|---|
| Beginning | 3, 8 and 15 s in | the two most alike of any two: intros don't all start at the same moment |
| Middle | at 25, 50 and 75% | the same moments on average, the thumbnail being one more |
| End | 15, 8 and 3 s before the end | the two most alike of any two |

In videos of less than a minute the ones at the edges are closer together. What a picture looks like is how strong its edges are in 8 directions in each of 4 x 3 cells (96 bytes, `PictureEdges`). To compare two of them, each value is only taken as above or below the usual one of its part of the video: 96 bits, and the share that differs gives the angle between the two pictures. The whole values find hardly more and take ten times as long. Two pictures count as alike from a cosine of 0.2 on, rising to 1; from 0.4 to 0.6 on is no better.

Two kinds of pictures tell nothing and are left out:

- **Blank ones**, as while a video fades in.
- **Common looks**: more than 2% of the videos, and more than 50, have one like it in the same part (counted among 500 videos spread over the library). Videos from one source often start with the same logo; without this rule, all of these would be alike. In a small library, the intro of a series still counts.

**What a video sounds like** (`Sounds`, 97 bytes) comes from its first and last 30 seconds and 10 seconds each at 25, 50 and 75%. `SoundBands` gives how loud each of 32 pitch bands from 100 to 4500 Hz is, 8 times a second. Moments where all bands are below -80 dB are quiet and left out. What is kept, for each band: how loud it is on average compared with the other bands (so that the volume doesn't matter), how much it varies, and how much it changes from one moment to the next; and the share of moments that aren't quiet. That tells speech from music, and one kind of room, voice or microphone from another; it doesn't find the same song. `SoundTable` compares two videos by what is unusual about each: every value as the number of standard deviations from the mean of the library (3 at most), and the angle between the two lists of 97. The same is 1, falling to 0 at 72 degrees (90 is what two unrelated videos have).

### 2. Label spreading (`LabelSpreading`)

1. Each video is linked to its 15 most alike; a link counts both ways.
2. 5 times: `score = 0.4 * sum(link * neighbour's score / sqrt(links of both)) + 0.6 * own categories`. One more column, "has any category", spreads the same way.
3. The `0.6 * own categories` of the video itself is taken out again, so that only its neighbours speak.
4. `confidence = (score + 0.05 * share of the category among the categorized videos) / (score of "any category" + 0.05)`, times the trust in the category, see below.
5. For a video that has categories, each confidence goes up or down by how often the category goes with the ones it has: `log-odds + 0.25 * sum(log(how much more often than usual)) / sqrt(number of its categories)`, counts smoothed by 10.

A video no categorized one is in reach of gets no suggestion.

**What the user refused** (`video_category_exclusions`: the x, "Not these", an unticked category that a rule gave, Remove under "Review added") counts three times:

- The video is never suggested that category again.
- It spreads like a category, as a minus: the videos like it are less likely to be suggested it. A confidence is never below 0.
- The category needs better reasons everywhere: trust = `videos in it / (videos in it + 2 * refusals)`.

A video that was left unticked counts for nothing: it may just mean "not now".

### 3. What is suggested (`CategorySuggestions`)

| | At least |
|---|---|
| Suggested to a video without categories | 30% |
| Suggested to a video that has 1 to 3 | 30% |
| Suggested to a video that has more | 20% |
| Ticked on the page | 50% |
| Added by itself, only to videos without any category | 70% |

At most 3 per video. Never the categories it has, nor the ones the user refused for it. The more categories a video has, the less sure its suggestions look, whatever they are worth: with one limit for all, videos with many would never get any.

The groups (`SuggestionGroups`) are found by label propagation along the links, among the videos sharing their first suggestion; the ones of fewer than 5 videos are put together, one group per category. One that is bigger than the user wants is cut into about equal parts: its surest video with the ones most like it, then the surest one left with the ones most like it, and so on. The surest groups come first.

### 4. Automatic categories

`video_categories.by_rule` is 2 for them, also for the ones they bring through links. The file name rules go first. Nobody checked them, so they **never spread** to other videos: one mistake can't grow. "Review added" keeps them (`by_rule` 0) or removes them for good. The work is done when the app starts, once its first page is there, if the library or the tags changed since the last time.

## Reading the videos

`ScreenshotsJob` takes the screenshots, then listens to the videos, a job of Android's scheduler, whether the app is open or not:

- Only while the device charges and is on a network that costs nothing (Wi-Fi). For videos on the network, only if the setting to make their thumbnails is on. It waits while something is playing.
- The newest videos first, 3 at a time. It works for 9 minutes at a time, since Android ends a job after 10, and starts again at once until all are done; then it looks for new videos every hour. A Galaxy Tab S6 Lite takes the ones of 30 to 50 videos a minute over Wi-Fi, and listens to 30 a minute.
- `SavedScreenshots` keeps the values, not the pictures, in `files/category_suggestions/screenshots`: about 1 KB per video. What they sound like is in `sounds` there, in the same way, about 200 bytes per video. Not in the cache: clearing it would cost hours of reading. The key is the size and path of the file, so a file that changed gets new ones.
- It runs in the `:scanner` process, which a damaged video may end without closing the app. The videos being read are noted in a file first. One that can't be read, ends the process or takes over a minute is tried once more, alone and after all the others, then never again. After a video that took too long, the job goes on 5 seconds later, by a deadline: only that wakes a device whose screen is off. With a wait alone, or with none, it took Android up to an hour, and so it does after a crash, which leaves no time to ask for a deadline.
- A server in trouble is not a damaged video. Before and after a video that can't be read, the job looks whether it is there (`findMissing`: `jcifs` gives an object for any file or share, there or not). If not, the first missing folder on the way to it, or the share, is left out with all in it, until an hour later. The same goes for everything that is left once 5 videos in a row can't be read, or if one hangs before the server gave anything at all in that turn (the duration of a video is the first thing asked for; to listen, the file is opened first).
- Android's own reader is used, which opens a video once for all 9; avos, which opens it for each, only where the other one can't.
- The sound is read by a small native library of its own (`src/main/jni/soundbands.c`), which uses the FFmpeg of the player and reads the file through `FileSource`, so through every protocol of the app: about 40 MB and 5 seconds per video. Android's `MediaExtractor` and `MediaCodec` took 25 to 45 seconds: decoding is slow, however it is fed, and through the player's HTTP relay the extractor reads far more than it needs. FFmpeg asks for 128 KB at a time: with 16 KB, most of the time went into waiting for the server. The sound of a video may change on the way, from stereo to mono for one, so what FFmpeg converts it with is set up again then: it crashed on that once.
- A video without sound, or with less than 2 seconds that aren't quiet, is known as that and not read again.

Until 95% of the videos have theirs, new ones count a thousand videos at a time (`settled`), since the links are found again each time, and the page tells how many are done. The screenshots and the sound are counted apart.

## How well it works

Measured on the library of a real user: 12,387 videos, 9,928 of them categorized, 121 categories. "Right" is the share of the videos whose first suggestion is a category they really have.

### The methods compared

The categories of a fifth of the videos hidden at a time. This was before the screenshots, with the thumbnail only.

| Method | All words | Without the words of the rules (1) | Hard videos (2) |
|---|---|---|---|
| **Label spreading** | **83%** | **73%** | **68%** |
| 15 most similar videos vote | 84% | 73% | 66% |
| Hierarchical clustering, every level | 80% | 69% | 62% |
| Label propagation / Louvain clusters | 76% / 75% | 66% / 64% | 62% / 60% |
| Hierarchical, one cut / soft mixture | 72% / 72% | 60% / 57% | 61% / 59% |
| K-means, 1000 / 300 groups | 71% / 69% | 58% / 57% | 57% / 57% |
| DBSCAN | 44% | 38% | 53% |
| Always the most common category | 32% | 32% | 48% |

(1) A video that matches a file name rule has its category already: the ones to suggest for hardly ever have these words. (2) The 644 videos categorized by hand that no rule matches.

What each clue brings, without the words of the rules, with the vote: words 55%, + time 65%, + pattern 71%, + thumbnail 73%.

### The weight of the pictures

The first suggestion right, among the videos that have screenshots (11,524), the rest of the weight being shared out as before:

| Pictures | All categories hidden (1) | One hidden | Given since two months, had none | ... had some |
|---|---|---|---|---|
| None | 72.2% | 49.9% | 62.4% | 44.1% |
| Thumbnail only, 18% | 72.8% | 51.1% | 63.0% | 45.2% |
| With the screenshots, 30% | 75.0% | 53.5% | 65.7% | 45.4% |
| **With the screenshots, 40%** | **75.4%** | **53.7%** | **65.7%** | **46.5%** |
| With the screenshots, 50% | 73.8% | 52.9% | 63.7% | 46.3% |

(1) Without the words of the rules. More weight for the edges or for the middle changes less than a point or two, up for some of these and down for others.

### The weight of the sound

Measured on 3,018 videos taken at random, comparing them only with each other: that makes everything harder than in the whole library, for all rows alike. Sound at a tenth of the weight, the rest shared out as before. The settings were chosen on one half of the videos; the gain on the other half, which had no part in that, is in brackets:

| | All categories hidden (1) | One hidden | Given since two months, had none | ... had some | Given since one month, had none | ... had some |
|---|---|---|---|---|---|---|
| Without sound | 66.7% | 45.2% | 67.7% | 47.3% | 71.3% | 50.9% |
| Sound, 5% (2) | 67.3% | 45.6% | 70.3% | 47.0% | 70.4% | 52.3% |
| **Sound, 10%** | **69.4%** (+2.5) | **46.3%** (+1.7) | **75.0%** (+10.0) | **47.7%** (+1.3) | **77.4%** (+5.9) | **54.7%** (+2.9) |
| Sound, 15% | 69.1% | 46.8% | 71.9% | 48.0% | 74.8% | 51.9% |
| Sound, 25% | 67.8% | 45.8% | 66.1% | 48.0% | 73.0% | 51.9% |
| Sound alone | 49.6% | 30.5% | 57.3% | 36.3% | 67.0% | 36.4% |

(1) Without the words of the rules. (2) This row and the last one with the cepstrum, see below. The margin of error of a gain is about half a point in the first column, 1 in the second and 2 to 3 in the others, which rest on 115 to 300 videos each.

What did less, or no better:

- **The same recording** (an intro or outro tune found at any moment, by fingerprints of which bands get louder): two videos that share one share a category 50 to 100% of the time, against 28% for any two, but only 3 in 10 of these videos had such a partner. On top of the kind of sound it added about a point in the first column, nothing sure in the others, and it needs an index to be fast enough.
- The bands as a **cepstrum** (what speech recognition uses): +1.8 in the first column at best.
- Only whether each value is **above or below** the usual one, which is enough for pictures: +1.8 in the first column at 10%, and a loss at 15%.
- The beginning, middle and end **compared apart**: no better than all together.

While only part of the videos were listened to, the suggestions are neither better nor worse than without sound.

### What refusing brings

The categories of 3,000 videos hidden (without the words of the rules), and the wrong suggestions of half of them refused, about 700; then the other half checked, on two samples. The wrong suggestions fall by 55 to 59%, the right ones by 17%. If a refusal counted as 3 videos, not 2, the wrong ones would fall by 64 to 70% and the right ones by 22%; the 1,000 surest are equally good, 93 to 95% right.

### What the user really did

Hiding categories flatters every method. So the suggestions were also made from the categories of an earlier day (backups two and one months old) and compared with the ones the user gave by hand since:

| Videos given a category since | First suggestion right | Always the most common | Right from 50% | Right from 60% | Right from 70% |
|---|---|---|---|---|---|
| Had none (668 / 378 videos) | 66% / 66% | 44% / 53% | 85% / 79% | 86% / 79% | 93% / 94% |
| Had some (1,071 / 730 videos) | 46% / 50% | 34% / 40% | 64% / 69% | 68% / 74% | 61% / 70% |

- "The most common" is the category given most often since, which nobody knew before.
- The last three columns rest on 10 to 160 suggestions each. They are low estimates: a good suggestion the user never added counts as wrong. They are why categories are added by themselves from 70% on only. The settings were chosen with this data too, which flatters them a little.
- Videos that have categories are harder: with one of them hidden, it is the first suggestion for 55% of them. And however sure a suggestion was, about a third was wrong: that is why nothing is added to them by itself.

### Checking again

`CategorySuggestionsAccuracyTest` runs these tests on the real classes, on a folder with the databases and thumbnails of a backup (see `TEST.md`). Its results, with the values a tablet made of the pictures, before the screenshots and with them:

| | First suggestion right, thumbnail only | With the screenshots |
|---|---|---|
| All categories hidden | 83.4% | 83.0% |
| The same without the words of the rules | 73.4% | 75.7% |
| One category hidden | 51.9% | 54.9% |
| Given in the last two months, to videos that had none | 62.9% | 65.7% |
| ... to videos that had some | 45.0% | 45.8% |
| Given in the last month, to videos that had none | 63.2% | 65.6% |
| ... to videos that had some | 48.4% | 49.5% |

Change a weight, a limit or a step only with this test on a real library, before and after. After a change in `VideoLikeness`, count its `VERSION` up, so that the links already saved are found again.

## Speed

On a Galaxy Tab S6 Lite (2022), 12,145 videos to compare, 11,697 of them with screenshots, a debug build:

| | |
|---|---|
| Everything compared, the first time or once 1% of the videos changed | 28 s, in the background, with its progress on the page |
| The page, first time after the app started | 5 s |
| The page, opened again | 1.5 s |

- The links are the slow part, every video against every other. They are kept in `cache/category_suggestions/links` (`SavedLinks`): a new video only gets its own, and all are found again once 1% of the videos changed. The values of the thumbnails are in `pictures` there (`SavedPictures`), by the name of the thumbnail's file, which is a new one each time one is made. Without these files everything is worked out again.
- A thumbnail that isn't there is never made, which would read the video over the network. The other clues decide until it is.
- Nothing is done when the app starts, unless categories are added by themselves. The work starts when the page or the details page of a library video opens, on threads (`Parallel`) that leave two processors free.
- No regular expression for each file name: starting one takes Android long enough to add 2 seconds.
