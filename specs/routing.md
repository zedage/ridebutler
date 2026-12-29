# Routing

[Index](README.md)

## Terms

- **Route metre**: distance from the start of the track, measured on the GPX line.
- **Exit**: route metre where the route is left, with the detour from there.
- **Detour**: one way on the road from the exit to the place, plus the air distance from the road to the place.
- **Back**: shortest way on the road from the place to any point of the route.

## Map matching (`MapMatcher`)

Hidden Markov model with Viterbi. Nearest-road matching fails below bridges and beside motorways.

- Observations: track points at least 25 m apart. Never interpolate: a chord between two points is not on the road.
- States: directed edges within 40 m (at most 8 edges). Emission: Gaussian, sigma 8 m.
- Transition: |road distance - track distance| / 8 m. Up to 15 m backward on an edge is noise. Turning round costs 80 m.
- Points that do not fit are skipped. After more than 5 points and 400 m a new chain starts. Parts above 200 m
  without a road are reported as gaps.

## Detours (`DetourSearch`)

One Dijkstra from the whole route instead of one route per place. Limit 20 km.

- Rating of an exit: `routeMetre + 3 * detour`. Lower is better.
- The route is processed in pieces of 1 km from the end to the start. A node is visited again only if the earlier exit has a
  better rating. So a place keeps later, longer exits for riders who are past the best one, and earlier passes of a round
  trip are not hidden by later ones.
- `nextExit(position, corridor)`: best rating among exits ahead with a detour within the corridor.
- Exits that only mean turning round are left out: if an earlier exit is more than 100 m back and each kilometre further makes the detour
  at least 0.9 km longer. So a passed place disappears.
- Places are bound to the nearest road within 200 m (and roads at most 5 m further). Never to motorways or their ramps;
  service areas are reached over their service roads.
- The way back is one search on the reversed graph.

## Sections (`Section`)

Only a part of the route is calculated. The list from it is the same as from the whole route, cut off at the look ahead `V`:

- To the front `V * 1.25 + 3 * corridor + 1 km`: an exit further on has a worse rating than any exit shown. The quarter is reserve for
  riding on.
- To the back `corridor / 0.9 + 2 km`: so far back can be the exit that shows that a place was passed. With less, passed places
  come back into the list.
- "Back" is measured to the section, not to the whole route. On round trips it can be longer than the shortest way, never shorter.
- `RegionPackage.missing` finds parts of the whole track without a map file from the index of the tiles. It also looks at the tiles
  around, so up to about 10 km after a border are only noticed when their section is calculated.

## Around the rider (`Surroundings`)

- One Dijkstra from the nearest road within 200 m of the rider (`RoadGraph.start`, the same as for the drawn way), up to the corridor.
- Distance: on the road, plus the air distance from the road to the place. Turning round at the start is allowed, one-way streets count.
- A pin first moves to the nearest road within 2 km (`onRoad`), not to a motorway: on a small map nobody hits a road exactly.
- No map file and no road near are states of their own (`Nearby.State`), never an empty list.

## The way to a place (`Detour`)

- Only on demand, in the roads around the place (detour + 8 km), again from the files: the network of the whole route is not kept.
- There: from the exit with the rating of the list, or from the rider if beside the route or past the exit (at most 30 km away).
- Around the rider it always starts at the rider. Without a route, or far from it, there is no way back.
- Back: Dijkstra to all junctions of the route up to 5 km after the exit (`MAX_MISSED_M`). Cheapest `way - 0.9 * missed route`,
  so leaving out some of the route must save more than a little.
- `DetourRide`: arrived within 40 m of the place or 30 m of the end of the road. Then back, until the end of the way back or
  150 m after that point on the route, however the rider got there.
- Checked against OSRM (see [testing.md](testing.md)): 838 of 853 ways within 10 % or 300 m.

## The drawn position

The arrow is not always where GPS says. This changes no distance.

- **On the line**: up to 25 m beside the route or the way of a detour, and at most 60 degrees across, the arrow is on the line. Riders keep to one
  side of the road, and GPS is not exact. Further away, or after a wrong turn, it shows the measured position.
- **Tunnels** (`Tunnels`): `roads.bin` does not know them, but the map tiles do (layer `roads`, `is_tunnel`, zoom 14). A point of the line
  is in a tunnel if one for cars is within 30 m and 30 degrees, and no open road in this direction is nearer. Tunnels less than
  150 m apart are one, because GPS needs some seconds.
- **In a tunnel** (`TunnelRide`): 2.5 s without GPS, and a tunnel at the last position or at most 50 m and 3 s ahead. Then on along the
  line with the mean of the last five speeds, at most to the end of the tunnel. A measured position always wins at once. Positions
  with an error above 50 m do not count until 30 s after the expected end. After a stop nothing is guessed.
- **Between two positions** (`SmoothRide`): on at the measured speed, along the line or in the direction of travel with the last turning. The
  error to the next position fades away in about a second. At most 1.5 s beyond the last position, near a tunnel 4 s. Braking never moves the
  arrow back, up to 15 m it waits instead. While standing, up to 5 m of noise do not count. Errors above 100 m are shown at once.
- The distances keep the last measured position: in a traffic jam a guess would make the way to the fuel station too short.

## The speed limit (`SpeedLimits`)

- Compared are all roads within 25 m and 35 degrees that may be ridden in this direction, also those without a known limit. Otherwise a road
  would get the limit of the one beside it.
- The nearest road counts. Others at most 6 m further are equally near: if their limits differ, the shown one stays if it is one of them,
  otherwise none is shown.
- Not known is never replaced by a guess from the kind of road.

## Known limits

- GPS can be missing elsewhere, such as in galleries or gorges: the arrow stops there. Without a line it also stops in tunnels.

- Turn restrictions are ignored: about 2 % of the detours are too short, mostly by less than 1 km in towns.
- Ferries, car trains, seasonal closures and conditional access are ignored.
- Roads for destination traffic are used like others.
