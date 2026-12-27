# Usage

## Before the tour

1. Save your tour as a GPX **track** on the phone. A route with only a few waypoints does not say which roads you take.
2. Open routecompanion, tap **Open GPX file** and choose it. With several tracks you choose the day.

## On the road

- Choose **Fuel**, **Food** or **Sleep**.
- The big number is the distance on your route until you leave it. Below it: how much further it is on the road.
- **Detour up to** sets how far you are willing to leave the route, in kilometres on the road.
- Tap a place to see it on the map, with opening hours if they are known.
- The target button follows your position. Without a position, distances count from the start.

## Rain

Tap the **lock**. Android asks whether to pin the app: tap **Got it**. Now drops cannot do anything.
To unlock, hold **volume up** for one second. A short press still changes the volume.

## Good to know

- Everything works without internet.
- Detours can be a little longer than shown: turn restrictions are not known to the app.
- Roads that need a permit count as closed. "No road is known" means that nothing is shown from that part.
- Opening hours come from volunteers and can be out of date.

## On a computer

The same calculation, with Docker:

```bash
./routecompanion.sh list --region data/out/switzerland --gpx ~/tour.gpx --category fuel --corridor 5
```

`--from KM` is your position, `--track N` chooses a track, `--csv FILE` writes the list to a file, in metres.
