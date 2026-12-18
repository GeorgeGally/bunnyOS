# Maths Champion

A games-stack entry after the Magic Eight Ball. Its splash is the chosen Friend cheering in a headband and a gold star medal, seen from a low camera: the golden hill sits at the bottom, the Friend rises from it a little wider at the feet than at the head, and four pastel keys (+ − × ÷) bob above the two-line title. Tapping the Friend makes it jump and cheer with happy closed eyes; tapping anywhere else opens a friendly "Coming soon!" page, and tapping that returns to the splash. The game itself is not built yet.

The Friend is drawn once per outfit by `FriendArt` (`Figure.CHAMPION`, two pictures: eyes open and happy closed eyes) from the shared rig; `ChampionGear` adds the headband and medal. An orange Friend gets a deeper red-orange band so it stays visible. The sky, clouds, hills and title are painted once per size, so each frame only moves the keys, the Friend and the sparkle ticks, and nothing animates unless the page is on screen.
