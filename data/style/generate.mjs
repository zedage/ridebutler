// Writes the map styles of the app. Run it again after an update of @protomaps/basemaps:
//   cd data/style && npm ci --ignore-scripts && node generate.mjs
import { writeFileSync } from "node:fs";
import { layers, namedFlavor } from "@protomaps/basemaps";

// Stronger roads than the original: the map is read in the sun, at a glance
const roads = {
  light: { highway: "#f29b38", major: "#ffd257", minor_a: "#ffffff", minor_b: "#ffffff", link: "#f7b85f", other: "#f4f4f4",
    highway_casing_early: "#a85e0a", highway_casing_late: "#a85e0a", major_casing_early: "#a8842a", major_casing_late: "#a8842a",
    minor_casing: "#8f8f8f", link_casing: "#a85e0a" },
  dark: { highway: "#c9781f", major: "#9c8033", minor_a: "#6b6b6b", minor_b: "#5c5c5c", link: "#a0672a", other: "#474747" },
};

// Local names, as on the road signs: "Genève", not "Geneva"
function localNames(layer) {
  const text = layer.layout?.["text-field"];
  if (text && JSON.stringify(text).includes('"name:en"')) {
    layer.layout["text-field"] = ["coalesce", ["get", "name"], ["get", "name:en"]];
    layer.layout["text-font"] = [layer.id.startsWith("water") ? "Noto Sans Italic" : layer.id.startsWith("places") ? "Noto Sans Medium" : "Noto Sans Regular"];
  }
  return layer;
}

for (const flavor of ["light", "dark"]) {
  const style = {
    version: 8,
    // The app replaces MAP_FILE by the path of the region on the device
    sources: { protomaps: { type: "vector", url: "pmtiles://file://MAP_FILE" } },
    glyphs: "asset://fonts/{fontstack}/{range}.pbf",
    sprite: `asset://sprites/${flavor}`,
    layers: layers("protomaps", { ...namedFlavor(flavor), ...roads[flavor] }, { lang: "en" }).map(localNames),
  };
  writeFileSync(`../../app/src/main/assets/style-${flavor}.json`, JSON.stringify(style));
}
