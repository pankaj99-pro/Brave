# BraveO

BraveO is a lightweight Android browser with a new-tab home screen, a feed
placeholder, a quick-access sheet, and a WebView for browsing websites such as
YouTube.

## Home and browsing

The home screen has a search/address field, working YouTube and Music shortcuts,
a Discover feed entry, and a quick-access Apps sheet. Search submits to Brave
Search or navigates to a URL. The feed currently shows an honest unavailable
state because no news provider is configured. Downloads, history, bookmarks,
settings, rewards, and tab management are not implemented; unavailable actions
are shown as such.

The browser uses one retained WebView instance while switching between Home,
Feed, and active browsing. Its page remains full-size under overlaid controls.
Browser controls hide after idle; an edge button brings them back, and scrolling
up also reveals them. Back/forward navigation, reload, loading feedback, and
network error recovery remain available.

YouTube fullscreen requests are handled natively. Fit, Fill, Original, and
1.0x-1.5x controls are available in fullscreen; closing the video-size panel
leaves playback fullscreen and a compact button reopens it. Fill is enabled
only when the page exposes video dimensions. Inline video size follows
YouTube's responsive layout; no fixed-height or crop workaround is applied.
Fullscreen scaling is applied to WebView's fullscreen custom view, so
compatibility may vary between WebView providers and needs device testing.

The WebView enables JavaScript and DOM storage because YouTube needs them, while
disallowing file/content access, mixed content, third-party cookies, and
JavaScript-created windows. WebView Safe Browsing is enabled, SSL errors are
rejected, and playback still requires a user gesture.

## GitHub Codespaces build

The devcontainer setup uses JDK 21 and installs only the Android SDK packages
needed by this project (API 35, Build Tools 35.0.0, and Platform Tools). It
does not install Android Studio or an emulator. SDK packages are kept under
`$HOME/Android/Sdk` and the setup script skips packages that are already
installed.
The setup persists `JAVA_HOME`, `ANDROID_HOME`, and `ANDROID_SDK_ROOT` for
Codespaces and shell sessions, and opts the Android CLI out of usage metrics.

After opening or rebuilding the Codespace, build the debug APK with:

```sh
./gradlew assembleDebug
```

The APK is written to
`app/build/outputs/apk/debug/BraveO.apk`. Download it from the Codespaces
Explorer or with `gh codespace cp`, then transfer it to an Android phone and
install it after allowing installs from that source.

The app requires Android API 26 or newer.

## Important limitations

The home wallpaper and feed illustrations are original gradients/shapes rather
than the reference's photographic artwork. The app does not block YouTube's own
video ads and will not bypass YouTube advertising, authentication, DRM, or
playback restrictions. Ordinary third-party web-content filtering is a
separate future feature and cannot guarantee that all tracking or advertising
is removed.
