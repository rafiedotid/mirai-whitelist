# Mirai Whitelist (based on LADB)

> Custom build of [LADB by tytydraco](https://github.com/tytydraco/LADB) (BSD 3-clause,
> see `LICENSE`) for personal use. Original LADB code and credit remain with Tyler Nijmeh.
> This build is NOT for the Google Play Store (per the LADB license).

Changes vs upstream LADB:
- App renamed to "Mirai Whitelist", applicationId `app.miraipedia.whitelist`
- One-tap "Whitelist Semua" button: whitelists all installed apps from Android Doze
  (`dumpsys deviceidle whitelist`) plus Google Play Services, then verifies the
  4 key apps (DANA, ShopeePay, SeaBank, Google Play Services)
- Individual quick buttons for DANA, ShopeePay, SeaBank, and Google Play Services
- Indonesian labels

# LADB

A local ADB shell for Android!

# How does it work?

LADB bundles an ADB server within the app libraries. Normally, this server cannot connect to the local device because it
requires an active USB connection. However, Android's Wireless ADB Debugging feature allows the server and the client to
speak to each other locally.

# Initial Setup

Use split-screen more or a pop-out window with LADB and Settings at the same time. This is because Android will
invalidate the pairing information if the dialog gets dismissed. Add a Wireless Debugging connection, and copy the
pairing code and port into LADB. Keep both windows open until the Settings dialog dismisses itself.

# Issues

LADB is sadly incompatible with Shizuku at the current moment. That means that if you have Shiuzuku installed, LADB will
usually fail to connect properly. You must uninstall it and reboot to use LADB.

# Troubleshooting

Most errors can be fixed by clearing the app data for LADB, removing all Wireless Debugging connections from Settings,
and rebooting.

# License

The license is mostly permissive other than it does not allow unofficial builds to be released to the Google Play Store.

# Support

Still confused? Email me at tylernij+LADB@gmail.com.

We also have a Telegram server here: https://t.me/ladb_support.

# Privacy Policy

LADB does not send any device data outside the app. Your data is not collected or processed.
