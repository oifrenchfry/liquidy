# Sharing wallpapers (plan, not built)

Goal: people can offer wallpapers they made (see `skills/live-wallpaper/SKILL.md`) to a community collection. Nothing
becomes public before a person has looked at it.

## How it would work
1. A separate public repository, `liquidy-wallpapers`, so large files stay out of the app.
2. A submission is a pull request with one folder: the video, a still preview, and `info.json` (title, author name as they
   want it shown, licence, where each part came from).
3. An automatic check rejects wrong formats, files over 20 MB, clips over 15 seconds and missing fields.
4. A maintainer watches every submission in full before merging. Automatic filters can help sort, never approve.
5. The app would only download from the merged list.

## Screening rules
Rejected: sexual or explicit content, profanity, hate, violence or gore, private people without consent, advertising,
other people's logos, characters or footage, fast flashing, and poor quality (visible loop jump, heavy blur or blocking).

Every listed wallpaper needs a way to report it, and a reported one is taken down first and checked afterwards.

## To decide before building
- Who reviews, and how fast.
- Licence for submissions (suggestion: CC0 or CC BY 4.0).
- Whether the app shows the collection or only links to it.
