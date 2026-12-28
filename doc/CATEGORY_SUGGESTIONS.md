# Category suggestions

Phone and tablet only. The library videos that have no category, and the ones that may miss some, are suggested categories, from the ones of the videos most like them (`Video/src/main/java/com/archos/mediacenter/video/recommendations/`):

- **Suggested categories page** (`CategorySuggestionsActivity`, a button at the end of the filter drawer): the videos in groups that are alike, some ticked; one tap gives a category to the ticked ones.
- **Details page** of a library video: up to 3 pills "+ name" under its own categories (`SuggestedCategoryPills`), not when opened from the player.
- **By itself**, off until the user turns it on at the top of that page.

## Method

### 1. How alike two videos are (`VideoLikeness`)

`0.55 words + 0.12 pattern + 0.15 time + 0.18 picture`, each from 0 to 1:

- **Words** of the file name: cosine of TF-IDF vectors, the ones "Similar videos" uses (`RecommendationIndex.words`).
- **Pattern** of the file: the same over the shape of the name (`IMG_2026` is `a_94`: runs of letters, runs of digits with their length; 14 characters), the extension, the resolution, the size (its power of 2).
- **Time** saved: `1 / (1 + hours between the two dates)`.
- **Picture**: how strong the edges of the thumbnail are in 8 directions in each of 4 x 3 cells (96 bytes, `PictureEdges`). Each value is compared to the usual one of the library; cosine, 0.2 and below counting as nothing.

### 2. Label spreading (`LabelSpreading`)

1. Each video is linked to its 15 most alike; a link counts both ways.
2. 5 times: `score = 0.4 * sum(link * neighbour's score / sqrt(links of both)) + 0.6 * own categories`. One more column, "has any category", spreads the same way.
3. The `0.6 * own categories` of the video itself is taken out again, so that only its neighbours speak.
4. `confidence = (score + 0.05 * share of the category among the categorized videos) / (score of "any category" + 0.05)`.
5. For a video that has categories, each confidence goes up or down by how often the category goes with the ones it has: `log-odds + 0.25 * sum(log(how much more often than usual)) / sqrt(number of its categories)`, counts smoothed by 10.

A video no categorized one is in reach of gets no suggestion.

### 3. What is suggested (`CategorySuggestions`)

| | At least |
|---|---|
| Suggested to a video without categories | 30% |
| Suggested to a video that has some | 40% |
| Ticked on the page | 50% |
| Added by itself, only to videos without any category | 60% |

At most 3 per video. Never the categories it has, nor the ones the user took off it or refused ("Not these", kept in `video_category_exclusions` like an untick).

The groups (`SuggestionGroups`) are found by label propagation over the likeness, among the videos sharing their first suggestion; the ones of fewer than 5 videos are put together, one group per category.

### 4. Automatic categories

`video_categories.by_rule` is 2 for them, also for the ones they bring through links. The file name rules go first. Nobody checked them, so they **never spread** to other videos: one mistake can't grow. "Review added" keeps them (`by_rule` 0) or removes them for good. The work is done when the app starts, once its first page is there, if the library or the tags changed since the last time.

## How well it works

Measured on the library of a real user: 12,387 videos, 9,928 of them categorized, 121 categories. "Right" is the share of the videos whose first suggestion is a category they really have.

### The methods compared

The categories of a fifth of the videos hidden at a time.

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

What each clue brings, without the words of the rules, with the vote: words 55%, + time 65%, + pattern 71%, + picture 73%.

### What the user really did

Hiding categories flatters every method. So the suggestions were also made from the categories of an earlier day (backups two and one months old) and compared with the ones the user gave by hand since:

| Videos given a category since | First suggestion right | Always the most common | Right from 50% | Right from 60% |
|---|---|---|---|---|
| Had none (668 / 378 videos) | 63% / 63% | 44% / 53% | 81% / 72% | 93% / 90% |
| Had some (1,071 / 730 videos) | 45% / 48% | 34% / 40% | 71% / 79% | 68% / 74% |

- "The most common" is the category given most often since, which nobody knew before.
- The last two columns rest on 19 to 162 suggestions each. They are low estimates: a good suggestion the user never added counts as wrong. The settings were chosen with this data too, which flatters them a little.
- Videos that have categories are harder: with one of them hidden, it is the first suggestion for 52% of them, among the first three for 74%. And however sure a suggestion was, a fifth to a third was wrong: that is why nothing is added to them by itself.

### Checking again

`CategorySuggestionsAccuracyTest` runs these tests on the real classes, on a folder with the databases and thumbnails of a backup (see `TEST.md`). Its results, with the thumbnails read on a computer and with the values a tablet made of them (Android shrinks pictures in its own way):

| | First suggestion right, computer | Tablet |
|---|---|---|
| All categories hidden | 83.4% | 83.4% |
| The same without the words of the rules | 73.4% | 73.4% |
| One category hidden | 51.8% | 51.9% |
| Given in the last two months, to videos that had none | 62.7% | 62.9% |
| ... to videos that had some | 44.4% | 45.0% |
| Given in the last month, to videos that had none | 63.5% | 63.2% |
| ... to videos that had some | 48.1% | 48.4% |

Change a weight, a limit or a step only with this test on a real library, before and after.

## Speed

On a Galaxy Tab S6 Lite (2022), 12,071 videos to compare:

| | |
|---|---|
| The very first time: thumbnails, links, spreading | 31 s, in the background, with its progress on the page |
| The page, first time after the app started | 3.6 s |
| The page, opened again | 1.3 s |

- The links are the slow part, every video against every other. They are kept in `cache/category_suggestions/links` (`SavedLinks`): a new video only gets its own, and all are found again once 1% of the videos changed. The values of the thumbnails are in `pictures` there (`SavedPictures`), by the name of the thumbnail's file, which is a new one each time one is made. Without these files everything is worked out again.
- A thumbnail that isn't there is never made, which would read the video over the network. The other clues decide until it is.
- Nothing is done when the app starts, unless categories are added by themselves. The work starts when the page or the details page of a library video opens, on threads (`Parallel`) that leave two processors free.
- No regular expression for each file name: starting one takes Android long enough to add 2 seconds.
