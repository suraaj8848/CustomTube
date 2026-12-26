# CustomTube

A light, unofficial YouTube app for Android phones. No adverts, no Shorts, no analytics.
Written in Kotlin, about 18 MB.

**[Download](https://github.com/suraaj8848/CustomTube/releases/latest)** · **[Install and set up](setup.md)** · **[Build it yourself](docs/DEVELOPMENT.md)** · **[Changes](CHANGELOG.md)**

<p>
<img src="assets/themes.jpg" width="24%" alt="Themes and colours">
<img src="assets/settings.jpg" width="24%" alt="Settings with search">
<img src="assets/downloads.jpg" width="24%" alt="Downloads">
<img src="assets/large.jpg" width="24%" alt="The app at 150% size">
</p>
<img src="assets/fullscreen.jpg" width="97%" alt="Fullscreen with subtitles">

## Main features
- **No adverts**, and nothing to set up for it
- **Background play**, also with the phone locked, and a small window over other apps
- **Downloads** up to the best quality, or sound only
- **SponsorBlock**: skips sponsors, intros and other marked parts
- **Google account**: subscriptions, playlists, history, likes and comments
- **Dislike counts** (Return YouTube Dislike)
- **Honest titles and pictures** (DeArrow)
- **Quality up to 4K**, set separately for Wi-Fi and mobile data

## Watching
- Small player at the bottom while you browse
- Swipe up for fullscreen, swipe down to leave it
- More videos inside fullscreen with a swipe up
- Double tap to skip, hold for faster playback
- Swipe for volume and brightness, pinch to fill the screen
- Speeds above 2×, loop, sleep timer, screen lock, sound only
- Pictures while seeking, and "go on where I stopped"
- Even loudness, skip silence, prefer the original language
- Subtitles centred at the bottom, size 70% to 200%

## Lists
- Hold a picture to play the video right there, without sound
- Videos can start by themselves where you stop scrolling (off at first)
- Hide Shorts, live, upcoming or watched videos
- Hide channels, or titles with certain words
- Home can be switched off completely
- Queue, and search inside playlists and channels

## Look
- 6 themes, 11 colours, and light, dark or black, in any combination
- App size 70% to 180%
- Uses the full speed of the screen, for example 120 Hz
- Glow around the video

## Small things that help
- A search bar that finds every setting
- A switch for every extra feature. Off means it does not run and contacts no server
- Incognito
- Downloads kept inside the app, or as normal files in `Movies/CustomTube`
- Messages about new videos of your channels
- Links in descriptions open directly, and links can start at a certain time
- Back goes one step at a time

## Privacy
- No server of its own, no analytics
- The Google login is stored encrypted on the phone and only sent to Google
- The app talks to YouTube, and to a helper such as SponsorBlock only while its switch is on
- YouTube still sees which videos you open. If you are signed in, they also go into your account's history, unless Incognito is on

## What it cannot do
- Cast to a TV, Android Auto, community posts
- Update itself: install the newer file over the old one

## Please note
CustomTube is a personal project. It is not made, approved or supported by Google or YouTube, and YouTube is a trademark of Google LLC. Apps like this are against YouTube's terms of service. In the worst case Google can block an account that is used with them, so use a spare one.

## Built with
[SmartTube's engine](https://github.com/yuliskov/MediaServiceCore) in the phone version of [NewTube](https://github.com/aleixrodriala/newtube), Media3, Jetpack Compose, Coil and OkHttp. Licences: [THIRD-PARTY.md](THIRD-PARTY.md).
