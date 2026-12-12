# End City Waypoints (Fabric, MC 1.21.11, Java 21+ / runs on 25)

Build: `gradle build` (or `./gradlew build` after `gradle wrapper`) -> build/libs/endcity-waypoints-1.0.0.jar

Commands (client side):
- /endcities seed <seed>        needed on servers (singleplayer auto-detects)
- /endcities scan [radius] [max] default 50000 blocks, nearest 5000
- /endcities clear
After scanning, leave and rejoin the world so Xaero loads the new "EndCities" waypoint set (End dimension).

