# Usage

## Before the tour

1. Save your tour as a GPX **track** on the phone. A route with only a few waypoints does not say which roads you take.
2. Open RideButler, tap **Menu**, **Open GPX file** and choose it. With several tracks you choose the day.
3. Open more files the same way, for example one for each day. All of them are on the map: the active one in blue, the others in grey.
   Distances and places are always those of the active one. **Menu**, **My routes** changes it.
4. **Menu**, **Close GPX file** removes the active one from the app. The file on your phone stays.

## On the road

- The map fills the screen. The four small symbols show how far it is to the next fuel station, food, groceries and place to sleep.
- Tap a symbol to switch these places on or off on the map. Several can be on at the same time. Groceries are supermarkets, small shops and
  bakeries.
- The **list button** above them (in landscape above **+**) opens the list of everything that is switched on, the next one first. The cross closes it.
- Where symbols lie on top of each other, only the distance of the top one is shown. Zoom in to see the others.
- Found a hotel and hungry? Switch on sleep and food, and tap the hotel: the map shows the restaurants around it. Their distances count from
  you. To count from the hotel, hold its spot on the map, see [Around another place](#around-another-place).
- In the list the big number is the distance on your route until you leave it. Below it: how much further it is on the road.
- **Detour up to** sets how far you are willing to leave the route, in kilometres on the road: 1, 2, 5, 10 or 20 km.
  The same setting is under **Menu**, **Longest detour**.
- The list shows the next 100 km of your route. The app loads the rest while you ride. **Menu**, **Look ahead** changes it to 50 km,
  200 km or the whole tour. The whole tour takes longer to open and is meant for planning at home.
- **Measuring the roads** in the list means: not known yet. It does not mean that nothing is there.
- Under that: what kind of place it is, and whether it is open now, for example "Italian, Pizza · open until 22:00" or "Hotel ★★★".
  Nothing about the hours means: not known. This is so for about half of the restaurants and most hotels.
- Tap a place in the list or on the map for details, with the opening hours of the week and the phone number if they are known.
- **Route there** in the details draws the way to a place in orange, and the way back dashed. On top you see how far it still is.
  - Once you were there, the way back begins. It leads to a point further on if you miss at most 5 km of your route, otherwise back
    to where you left it. On the route the detour disappears by itself. The cross ends it at any time.
  - Taken a wrong turn? Tap the place again, then **New route from here**.
  - Signs come first: the app knows one-way streets, but no turn restrictions, no road works and no winter closures.
- **Google Maps** and **Booking.com** in the details search for the place there, with photos, ratings and prices. This needs
  internet. Check the name: a small guest house may not be on Booking.com, and then others are shown.
- **Exact spot** shows a pin in Google Maps where the place is on our map. Use it if the search finds another one or several.
- The map follows you as soon as you are on the route. Move it by hand and it stops. It starts again after 20 seconds of riding
  without a touch. Standing still does not count, and details of a place stay open.
- The **target button** (circle with a cross) brings you back to your position at once. Without GPS it waits for it.
- **3D** tilts the map and turns it so that your direction is always on top, also on foot after some metres. Tap it again for the flat map with north on top.
- **+** and **-** change the zoom, or use two fingers. The app remembers it for 3D and flat, also after a restart.
- **Auto zoom** works in 3D while the map follows you: the slower you ride, the nearer the map. **+** and **-** still work, then everything
  is a bit nearer or further away. Switch it off under **Menu → Auto zoom**, and the zoom stays as you set it.
- At the edge you see your **speed** from GPS, and the **speed limit** as a small sign. The number turns red if you are more than 2 km/h
  too fast. No sign means: not known. This is common on small roads. Road works, changing signs and limits for certain hours are
  not known to the app. The sign at the road always counts.
- In a **tunnel** without GPS the arrow goes on at your last speed and waits at the end for GPS. The distances do not count on
  meanwhile, because nobody knows whether you are in a traffic jam. This works on your route and on the way to a place.
- On the route the arrow is drawn on the line, even if you ride some metres beside it. After a wrong turn it leaves the line.
- Without a position, distances count from the start.

## Around me

Looking for something to eat right now, wherever you are? Open a list and tap **Around me**.

- It shows the places around you in all directions, the nearest on the road first. **On the route** brings you back to the places ahead,
  and so does opening a GPX file.
- **Up to** sets how far away they may be. It is the same setting as the detour.
- The distances start at your position and count on while you move. Turning round is allowed.
- **Route there** starts where you are. If your route is near, the way back to it is shown too.
- Without an open GPX file the app starts with it by itself.

## Around another place

What is there in the next town, or near the hotel? **Hold** a spot on the map until the pin appears.

- The pin moves to the nearest road. The list shows the places around it, measured on the road **from the pin**, not from you.
- The four symbols count from the pin too, and have a violet frame as long as it is there. Tap them to switch places around the pin on or off.
- The cross beside "Around the pin" or the **target button** brings you back.
- **Route there** appears for places that belong to your route or are at most 30 km away from you. For others use **Google Maps**.

## Rain

Tap the **lock**. Android asks whether to pin the app: tap **Got it**. Now drops cannot do anything.
The very first time Android also explains the full screen: tap **Got it** there too, the volume key works only after that. So try
the lock once at home.
To unlock, hold **volume up** for one second. A short press still changes the volume.

## Light or dark

The map is light, because that is easier to read in the sun. For the night choose **Menu**, **Light or dark**. With
**Like the phone** the app changes together with the rest of your phone.

## Language

RideButler follows the language of your phone: German, French or Italian, otherwise English. Names on the map stay as on the road signs.
The names of buttons in this guide are the English ones.

## Good to know

- On the way everything works without internet. Only loading maps and updates needs it.
- Tours over a border need the maps of both countries. **Menu**, **Map files** loads, updates and deletes them.
- A place you have passed disappears from the list, unless the route comes back to it.
- Detours can be a little longer than shown: turn restrictions are not known to the app.
- Roads that need a permit count as closed. "No road is known" means that nothing is shown from that part.
- "Shops are still missing here": your places are from before version 0.17. The app loads newer ones by itself in a Wi-Fi network, and uses
  them after the next start.
- Kitchens, stars and opening hours come from volunteers and can be out of date. Public holidays are not known to the app. For fuel stations
  it never says "closed", because many have a machine that nobody has entered.

## On a computer

The same calculation, with Docker:

```bash
./ridebutler.sh list --region data/out/switzerland,data/out/france --gpx ~/tour.gpx --category fuel --corridor 5
```

`--from KM` is your position, `--ahead KM` limits how far ahead is searched (otherwise the whole track), `--track N` chooses a track, `--csv FILE` writes the list to a file, in metres. `--ways FILE` writes the ways to all listed
places and back as GPX.
