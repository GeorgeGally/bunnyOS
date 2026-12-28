# Steps: badges and rewards

The Steps page opens on a splash (a trail of bunny paw prints and nothing else), then shows the Friend over today's count. On a day that has earned a badge the Friend wears that medal. Scrolling down brings the medal page, then the week and month bar graphs.

The medal page shows the last seven days as big medals round the dial, today at the top and the days before it running back anticlockwise, each with its day letter. The middle shows the steps of the day whose letter is filled in: today, until another medal is tapped.

## Badges

A day earns the best badge its step total reaches.

| Badge | Default goal |
|---|---|
| Bronze | 3000 steps |
| Silver | 6000 steps |
| Gold | 10000 steps |

- A day below bronze has an empty slot. Nothing is said about it and nothing is lost.
- On the medal page today's slot wears a ring in the system colour that fills from the badge already held to the next one.
- The Friend hops with a few sparks each time the page opens on a day with a medal. A new medal pops in with a buzz, once (also when it was earned while the page was closed).
- The medal takes the place of anything the Friend wears or holds over its tummy (camera, bell, satchel, star medal) while the Friend is on the Steps page.
- Medal colours are fixed whatever the system colour. Gold has a scalloped edge and silver a second ring, so they differ by more than colour.
- A badge is for keeps: it stays when the 35-day step history forgets the day and when a parent later raises the goals. Lower goals only add badges for days still in the history.

Parents change the goals under **Step goals** in the family app's Settings (`GET`/`PUT /api/v1/steps`, see `companion/bunnytalk/production/README.md`). The watch asks when the Steps page opens and with each Friend voice check, keeps its last copy, and uses the defaults when it was never paired.

## Rewards

Badge days unlock things. Every badge day counts towards the outfits in Outfit of the Day; silver and gold days bring things for the Friend. A gold day also counts as a silver and a badge day.

| Reward | Where | Needs |
|---|---|---|
| Skye's outfit | Outfit of the Day | 1 badge day |
| Sports band | Friend, hats | 1 silver day |
| Star medal | Friend, accessories | 1 gold day |
| Juno's outfit | Outfit of the Day | 3 badge days |
| Balloon | Friend, accessories | 3 silver days |
| 3D glasses | Friend, glasses | 2 gold days |
| Pepper's outfit | Outfit of the Day | 6 badge days |
| Flower crown | Friend, hats | 3 gold days |
| Comet's outfit | Outfit of the Day | 10 badge days |
| Hero cape | Friend, accessories | 5 gold days |
| Goldie's outfit | Outfit of the Day | 15 badge days |

- A locked reward is shown in grey with a padlock and the medal and number it takes: in the closet of Outfit of the Day, and in the Friend's hat, glasses and accessory rings. The crown passes over locked ones. Asked for by voice, the Friend says it is a step prize.
- Everything the Friend could already wear stays free.
- Each reward has one "You unlocked ...!" moment on the Steps page, shown once.
- The Friend wears its rewards wherever the app draws it. The system watch face uses baked pictures of each Friend and shows no hats, glasses or accessories at all.

## Where it lives

- `steps/Badges.kt`: goals, badges, the pages of the stack, the last seven days, how badges are stored. `steps/Rewards.kt`: the ladder. Both plain Kotlin, tested in `BadgesTest` and `StepsViewTest`.
- `steps/StepHistoryStore.kt`: step counts, badges, goals and shown celebrations in the `bunny_steps` preferences.
- `steps/MedalsPage.kt`, `steps/WalkingBunny.kt` (the Friend and its medal), `steps/Medal.kt`, `steps/StepsSplash.kt`, `steps/Unlocked.kt`: the drawing.
- `friends/Wardrobe.kt` (the `reward` of a hat, pair of glasses or accessory), `ootd/Outfit.kt` (`rewardLooks`).

## Testing on the emulator

Debug builds only; the emulator's own step feed is ignored once a count has been set by hand.

```sh
adb shell am start --activity-single-top -n com.bunnyos/.steps.StepsActivity --el steps 6200   # today's count
adb shell am start -n com.bunnyos/.MainActivity --es wear "HAT:FLOWER_CROWN,EXTRA:HERO_CAPE"    # dress the Friend
adb shell am start -n com.bunnyos/.MainActivity --es picker EXTRA                               # open a ring of the Friend's editor
```

Earlier days are staged by writing `time/<date>` and `count/<date>` into `shared_prefs/bunny_steps.xml` with `run-as`.
