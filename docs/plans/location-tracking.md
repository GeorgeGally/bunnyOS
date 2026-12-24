# Location tracking

**Date:** 2026-12-19 · Builds on [find my watch](find-my-watch.md).

A parent sees where the watch is and where it has been, also for the time it had no Wi-Fi. Parents switch it on and off in BunnyTalk; it is **off until one does**. The child sees that it is on.

## What it can and cannot do
GPS needs no connection, so the watch records everywhere. Sending needs one: Wi-Fi, a paired phone nearby, or LTE on a watch that has it. A Wi-Fi watch on its own in the street therefore stores its trail and sends it when it is next online. Until then the parent sees the last known place and "Offline since …". Live tracking away from Wi-Fi needs an LTE watch or the phone nearby. This is not a safety tracker.

## On the watch (`com.bunnyos.track`)
| Situation | What it does |
|---|---|
| Moving (motion sensor, or two fixes clearly apart, in the last 5 min) | A position every 2 min; every minute and more exact with *High accuracy while out* |
| Worn and still | Every 12 min |
| Off the wrist and still | Nothing recorded; says it is there every 15 min |
| Off the wrist but moving | Recorded: it is being carried, in a bag or as a pendant |
| Battery under 10% | Nothing recorded; says so every 15 min |
| No permission, or location off | Nothing recorded; the parent is told which |

- A foreground service of type location, because Android lets nothing else use location every few minutes with the screen off (WorkManager runs every 15 min at best). The watch sleeps between two looks: an exact alarm or the significant-motion sensor wakes it. A look takes 30 s at most (45 s with high accuracy) and ends at the first good fix.
- Positions wait in the encrypted BunnyTalk store: three days at most, then the oldest go. They are sent in batches of 50, newest first, so the current place shows before the rest of the trail. A batch is deleted once the server has it, so a dropped connection loses nothing.
- With something to send and no network, the watch asks Android to bring one up, for 20 s, at most every 15 min.
- It goes on after a restart. The switch is kept on the watch; a change arrives by push, with any answer of the server, or when the app is opened.
- Permission: once a parent switches it on, the watch says "Mum and Dad want to see where your watch is" with **Allow** and **Later**. Allow asks for location, then once opens Android's page for *Allow all the time*. Location while bunnyOS is in use is enough: bunnyOS is the watch's home, so it starts recording each time the watch is looked at and goes on with the screen off. *All the time* also lets it start again after a restart before the next look. The adb grant in [find my watch](find-my-watch.md#locate) works too.
- The child is told each time it is switched on, and sees a small pin at the bottom of every bunnyOS page, always-on clock included, and Android's own ongoing notification. The separate watch face does not draw the pin.

## On the server and the page
API, storage and limits are in the [BunnyTalk README](../../companion/bunnytalk/production/README.md#location-tracking). Parents only; every position sealed at rest; 14 days; never in a log, an error or a push. Off means off: what was recorded before the switch went off and arrives later is dropped, and so is everything from before a *Clear*.

The browser loads OpenStreetMap tiles itself. A tile address names a square of the world grid, so OpenStreetMap learns roughly the area, and the phone's address, but no position, name or account. A stretch of more than 25 minutes without a position is dotted: the way between is not known.

## Only the real watch can show
- Battery use over a day, with and without high accuracy.
- Whether alarms keep 2 minutes in deep sleep, and how fast GPS finds a fix on the wrist, in a pocket or indoors.
- The wrist and motion sensors (the emulator has neither).
- Whether Android brings Wi-Fi up when asked, away from a known network.
- Delivery of the push while the watch sleeps.
