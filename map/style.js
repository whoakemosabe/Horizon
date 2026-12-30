// A quiet dark map, so the weather is what you see. Data: OpenStreetMap, through OpenFreeMap.
const name = ['coalesce', ['get', 'name:latin'], ['get', 'name']]
const place = (id, filter, minzoom, size, color, extra = {}) => ({
  id, type: 'symbol', source: 'osm', 'source-layer': 'place', minzoom, filter,
  layout: {
    'text-field': name, 'text-font': ['Noto Sans Regular'], 'text-size': size, 'text-max-width': 7,
    'symbol-sort-key': ['get', 'rank'], 'text-padding': 6, 'text-offset': [0, -1.15], ...extra,
  },
  paint: { 'text-color': color, 'text-halo-color': 'rgba(8,14,28,.85)', 'text-halo-width': 1.4 },
})
export const style = {
  version: 8,
  glyphs: 'https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf',
  sources: { osm: { type: 'vector', url: 'https://tiles.openfreemap.org/planet' } },
  layers: [
    { id: 'land', type: 'background', paint: { 'background-color': '#222e45' } },
    {
      id: 'ice', type: 'fill', source: 'osm', 'source-layer': 'landcover', filter: ['==', ['get', 'class'], 'ice'],
      paint: { 'fill-color': '#33415c', 'fill-antialias': false },
    },
    { id: 'water', type: 'fill', source: 'osm', 'source-layer': 'water', paint: { 'fill-color': '#0d1628' } },
    // The weather goes in here.
    {
      id: 'road', type: 'line', source: 'osm', 'source-layer': 'transportation', minzoom: 5.5,
      filter: ['match', ['get', 'class'], ['motorway', 'trunk', 'primary'], true, false],
      paint: { 'line-color': '#8b9bbb', 'line-opacity': ['interpolate', ['linear'], ['zoom'], 5.5, .12, 9, .4], 'line-width': ['interpolate', ['linear'], ['zoom'], 5, .5, 10, 1.6] },
    },
    {
      id: 'shore', type: 'line', source: 'osm', 'source-layer': 'water', filter: ['==', ['get', 'class'], 'ocean'],
      paint: { 'line-color': '#9fb2d6', 'line-opacity': .45, 'line-width': .8 },
    },
    {
      id: 'border', type: 'line', source: 'osm', 'source-layer': 'boundary',
      filter: ['all', ['==', ['get', 'admin_level'], 2], ['!=', ['get', 'maritime'], 1]],
      paint: { 'line-color': '#9fb2d6', 'line-opacity': .5, 'line-width': .8, 'line-dasharray': [3, 2] },
    },
    place('village', ['match', ['get', 'class'], ['village'], true, false], 8, 11, '#b9c5dc'),
    place('town', ['==', ['get', 'class'], 'town'], 5.6, 12, '#d3dcee'),
    place('city', ['==', ['get', 'class'], 'city'], 3.5, 13.5, '#ffffff'),
  ],
}
