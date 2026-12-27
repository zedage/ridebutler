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

## Known limits

- Turn restrictions are ignored: about 2 % of the detours are too short, mostly by less than 1 km in towns.
- Ferries, car trains, seasonal closures and conditional access are ignored.
- Roads for destination traffic are used like others.
