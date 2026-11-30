# Halo privacy policy

**Effective date:** 30 November 2026

Halo is a floating app switcher for Android, developed by Yogesh Paliyal. In short: **Halo does not collect, store on a server, share or sell any of your data.** The app has no internet permission, so it cannot send anything off your phone.

## What Halo keeps on your phone

Halo saves only its own settings, in the app's private storage on your device:

- the apps you picked as favourites, and their order
- where the bubble sits on the screen, and whether it's turned on
- your gesture settings: tap action, hold delay and haptics

This information never leaves your phone through Halo. It is deleted when you uninstall the app or clear its storage.

**Android backup:** if you have Android's device backup turned on, Android may include these settings in your phone's backup to your Google account, so they come back if you reinstall. That backup is run by Android and Google under [Google's privacy policy](https://policies.google.com/privacy), not by Halo. You can turn it off in your phone's backup settings.

## Permissions and why Halo needs them

| Permission | What Halo uses it for |
| --- | --- |
| Display over other apps | Draws the bubble and the app menu on top of other apps. |
| Usage access (optional) | Finds which apps you opened recently, to fill the outer ring of the menu, and, only if you pick apps to hide the bubble in, which app is on screen. Halo reads this on your phone as it needs it and does not save or send it. Without this permission, Halo shows favourites only. |
| Foreground service | Keeps the bubble running while it's turned on. |
| Notifications | Shows a silent notification while the bubble is on, with a Stop button. |
| Run at startup | Turns the bubble back on after your phone restarts or Halo updates, but only if it was on before. |
| Notification access | Optional and off by default. Used only to know which apps have notifications waiting, so Halo can show a dot on them. Halo never reads, stores or sends what a notification says. |
| Photo picker (optional) | Only if you choose "Your photo" for the bubble: Android shares just the one image you pick. Halo keeps a small 256 px copy in its private storage. It never leaves your phone. |
| Recap tally (on your phone) | Which apps you open with Halo, when (hour) and with which gesture, as daily counts for the last 62 days. Used only to make your Recap on your phone; never uploaded. You can reset it from the Recap. |
| Modify system settings (optional) | Only to change screen brightness from the brightness slider around the dial. Halo asks for it the first time you use that slider and changes nothing else. Media volume needs no permission. |
| Accessibility service (optional) | Only if you use the Screen off action: Halo's "Halo screen off" accessibility service locks your phone, like pressing the power button. Halo asks you first and opens Accessibility settings only if you agree. The service listens to no events, can't read your screen or what you type, and doesn't control other apps. It collects, stores and shares nothing. You can turn it off any time in Accessibility settings. |
| List installed apps | Shows your apps so you can choose favourites, and opens the app you pick. The list stays on your phone. |

Halo has **no** internet, location, contacts, camera, microphone or storage permissions.

## Analytics, ads and tracking

Halo has no analytics, crash reporting, advertising or tracking code, and no account or sign-in.

## Where you download Halo

The store or site you install Halo from may collect information under its own policy. For example, Google Play and GitHub keep download statistics. As the developer, I only see totals, such as the number of downloads or installs, never who you are.

## Children

Halo isn't directed at children and collects no data from anyone, including children.

## Changes to this policy

If this policy changes, the new version will be posted here with a new effective date. The full history is in this repository's commit log.

## Contact

Questions or concerns: [open an issue on GitHub](https://github.com/yogeshpaliyal/Halo/issues).

Halo is open source, so you can check every claim in this policy in the code: https://github.com/yogeshpaliyal/Halo
