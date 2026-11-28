# Changelog

## 2.4.0

- **Adding a second person to a call works.** The add-person search kept the previous name and the new one was typed after it; the search box is now always emptied first.
- **Setup explains ADB precisely:** *Settings → Debug → ADB Enabled* on the Portal, then `adb tcpip 5555` from a computer, and what to redo after a Portal restart.
- **Take screenshot:** a button and an action that save what the Portal shows to *Media → portal_tv*.
- **Clear errors:** a button or action that can't reach the Portal says why, instead of "Unknown error".
- **Nicknames rename switches straight away**, without a restart.
- **Ready for Home Assistant 2027.8:** the Contacts and Remote devices are linked to the Portal TV device the new way (`via_device_id`), which removes the deprecation warning.
- Menus have short descriptions; the contact controls are called switches everywhere.
- Removed the link to the Portal's address on the device page (the Portal has no web page) and three State values the sensor no longer reports.
