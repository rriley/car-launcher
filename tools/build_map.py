#!/usr/bin/env python3
"""Builds app/src/main/assets/gcc.map, the launcher's offline map, from OpenStreetMap data.

    python3 -m venv venv && venv/bin/pip install osmium shapely pyshp
    curl -LO https://download.geofabrik.de/asia/gcc-states-latest.osm.pbf
    curl -LO https://download.geofabrik.de/asia/gcc-states.poly
    curl -LO https://osmdata.openstreetmap.de/download/land-polygons-split-4326.zip
    unzip -j land-polygons-split-4326.zip '*/land_polygons.*'
    venv/bin/python tools/build_map.py gcc-states-latest.osm.pbf gcc-states.poly \\
        land_polygons.shp app/src/main/assets/gcc.map

It takes some minutes and several GB of memory. The result is a database derived from
OpenStreetMap, (c) OpenStreetMap contributors, under the Open Database License (ODbL).

The file, big-endian (MapData.kt reads it):

    "CMAP", version byte, date as 10 ASCII characters, level count byte
    per level: cell zoom byte, entry count int, index position int
    per level, its index, sorted by key: key int (x << 16 | y), position int, length int, flags int
    the cells, each zlib-compressed

A cell is one Web Mercator tile at the level's cell zoom, measured in 4096 units a side; shapes may
reach a little outside it. Flags: 1 = the cell's background is sea, 2 = inside the mapped area. A
length of 0 means only background; a cell missing from the index is plain land. Inside a cell
(numbers are varints, coordinates are zigzag varints relative to the point before):

    names: count, then per name its byte length and UTF-8 bytes
    areas: count, then per area its kind (0 land, 1 green, 2 water), ring count, and per ring its
           point count and points
    roads: count, then per road its class (see ROADS, +16 for a ramp), name number (0 = none,
           else index + 1), point count and points
    places: count, then per place its rank (0 city, 1 town, 2 village or suburb, 3 smaller), name
           index, x and y
"""
import math
import struct
import sys
import zlib
from collections import defaultdict
from multiprocessing import Pool

import numpy
import osmium
import shapefile
import shapely
from shapely.geometry import LineString, MultiPolygon, Polygon, box, shape

VERSION = 1
UNITS = 4096
WORLD = 1 << 25  # Mercator units used while building: one unit of the finest level's cells.
ROADS = {
    "motorway": 0, "trunk": 1, "primary": 2, "secondary": 3, "tertiary": 4,
    "residential": 5, "unclassified": 5, "living_street": 5, "road": 5,
    "service": 6, "track": 7,
}
PLACES = {
    "city": 0, "town": 1, "village": 2, "suburb": 2, "island": 2,
    "hamlet": 3, "neighbourhood": 3, "quarter": 3,
}
# (cell zoom, highest road class, highest place rank, smallest area in square units of the level)
LEVELS = [(7, 2, 1, 60), (10, 4, 2, 60), (13, 7, 3, 60)]
LAND, GREEN, WATER = 0, 1, 2


def project(lon, lat):
    y = math.asinh(math.tan(math.radians(lat)))
    return (lon + 180) / 360 * WORLD, (1 - y / math.pi) / 2 * WORLD


def project_geometry(geometry):
    def convert(points):
        points = points.copy()
        lat = numpy.radians(points[:, 1])
        points[:, 0] = (points[:, 0] + 180) / 360 * WORLD
        points[:, 1] = (1 - numpy.arcsinh(numpy.tan(lat)) / math.pi) / 2 * WORLD
        return points
    return shapely.transform(geometry, convert)


def label(tags):
    return (tags.get("name:en") or tags.get("name") or "").strip()


def read_osm(path):
    roads, areas, places = [], [], []
    factory = osmium.geom.WKBFactory()
    wanted = osmium.filter.KeyFilter("highway", "place", "natural", "landuse", "leisure", "waterway")
    # The filter for areas runs inside, so multipolygon relations are put together first.
    source = osmium.FileProcessor(path).with_areas(
        osmium.filter.KeyFilter("natural", "landuse", "leisure", "waterway"),
    ).with_filter(wanted)
    for item in source:
        tags = item.tags
        if item.is_node():
            rank = PLACES.get(tags.get("place"))
            if rank is not None and label(tags):
                places.append((*project(item.location.lon, item.location.lat), rank, label(tags)))
        elif item.is_way():
            kind = tags.get("highway")
            if kind is None:
                continue
            ramp = kind.endswith("_link")
            road = ROADS.get(kind.removesuffix("_link"))
            if road is None or tags.get("area") == "yes":
                continue
            if road == 6 and tags.get("service") in ("parking_aisle", "driveway", "drive-through"):
                continue
            points = [project(n.lon, n.lat) for n in item.nodes if n.location.valid()]
            if len(points) > 1:
                name = label(tags) or (tags.get("ref") or "" if road <= 3 else "")
                roads.append((LineString(points), road + (16 if ramp else 0), name))
        elif item.is_area():
            kind = area_kind(tags)
            if kind is None:
                continue
            try:
                geometry = shapely.from_wkb(factory.create_multipolygon(item))
            except RuntimeError:  # A broken outline.
                continue
            areas.append((project_geometry(geometry), kind))
    return roads, areas, places


def area_kind(tags):
    if tags.get("intermittent") == "yes" or tags.get("seasonal") == "yes":
        return None
    if (tags.get("natural") == "water" or tags.get("landuse") in ("reservoir", "basin")
            or tags.get("waterway") == "riverbank"):
        return WATER
    if (tags.get("leisure") in ("park", "garden", "golf_course")
            or tags.get("landuse") in ("grass", "forest", "recreation_ground")
            or tags.get("natural") == "wood"):
        return GREEN
    return None


def read_poly(path):
    """The outline of the extract, in degrees."""
    rings, ring = [], None
    for line in open(path):
        parts = line.split()
        if len(parts) == 2:
            ring.append((float(parts[0]), float(parts[1])))
        elif parts == ["END"]:
            if ring:
                rings.append(Polygon(ring))
            ring = []
        else:
            ring = []
    return shapely.union_all(rings)


def read_land(path, bounds):
    reader = shapefile.Reader(path)
    window = box(*bounds)
    pieces = [shapely.make_valid(shape(s.__geo_interface__)) for s in reader.iterShapes(bbox=bounds)]
    return [project_geometry(polygons(shapely.intersection(p, window))) for p in pieces]


def polygons(geometry):
    parts = [p for p in shapely.get_parts(geometry, return_index=False) if p.geom_type != "GeometryCollection"]
    flat = []
    for part in parts:
        flat.extend(p for p in shapely.get_parts(part) if p.geom_type == "Polygon" and p.area > 0)
    return MultiPolygon(flat)


def window_of(x, y, size, margin=0.0):
    return x * size - margin, y * size - margin, (x + 1) * size + margin, (y + 1) * size + margin


def spread_lines(roads, zoom, highest):
    """Gives each cell its pieces of the roads."""
    size = WORLD >> zoom
    margin = size / UNITS * 8
    cells = defaultdict(list)
    for line, road, name in roads:
        if road % 16 > highest:
            continue
        x0, y0, x1, y1 = (int(v // size) for v in line.bounds)
        if x0 == x1 and y0 == y1:
            cells[x0, y0].append((line, road, name))
            continue
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                piece = shapely.clip_by_rect(line, *window_of(x, y, size, margin))
                if not piece.is_empty:
                    cells[x, y].append((piece, road, name))
    return cells


def spread_areas(areas, zoom, smallest):
    size = WORLD >> zoom
    unit = size / UNITS
    cells = defaultdict(list)
    for geometry, kind in areas:
        if geometry.area < smallest * unit * unit:
            continue
        x0, y0, x1, y1 = (int(v // size) for v in geometry.bounds)
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                if x0 == x1 and y0 == y1:
                    piece = geometry
                else:
                    piece = cut(geometry, x, y, size)
                if not piece.is_empty:
                    cells[x, y].append((piece, kind))
    return cells


def cut(geometry, x, y, size):
    window = box(*window_of(x, y, size, size / UNITS * 8))
    if not geometry.is_valid:
        geometry = shapely.make_valid(geometry)
    return polygons(shapely.intersection(geometry, window))


def spread_land(land, bounds):
    """The land in every cell of every level: "sea", "land" or its shape."""
    tree = shapely.STRtree(land)
    x_min, y_max = project(bounds[0], bounds[1])
    x_max, y_min = project(bounds[2], bounds[3])
    result = {}
    todo = []
    first = LEVELS[0][0]
    size = WORLD >> first
    for x in range(int(x_min // size), int(x_max // size) + 1):
        for y in range(int(y_min // size), int(y_max // size) + 1):
            window = box(*window_of(x, y, size, size / UNITS * 8))
            pieces = [cut(land[i], x, y, size) for i in tree.query(window)]
            todo.append((first, x, y, shapely.union_all(pieces, grid_size=0.01)))
    levels = {level[0] for level in LEVELS}
    while todo:
        zoom, x, y, geometry = todo.pop()
        size = WORLD >> zoom
        window = box(*window_of(x, y, size, size / UNITS * 8))
        if geometry.is_empty or geometry.area < 1:
            state = "sea"
        elif geometry.area > window.area * 0.999999:
            state = "land"
        else:
            state = geometry
        if zoom in levels:
            result[zoom, x, y] = state
        if zoom == LEVELS[-1][0]:
            continue
        for cx in (2 * x, 2 * x + 1):
            for cy in (2 * y, 2 * y + 1):
                if isinstance(state, str):
                    part = Polygon() if state == "sea" else box(
                        *window_of(cx, cy, size // 2, size / UNITS * 8))
                else:
                    part = cut(state, cx, cy, size // 2)
                todo.append((zoom + 1, cx, cy, part))
    return result


def varint(out, value):
    while value > 127:
        out.append(value & 127 | 128)
        value >>= 7
    out.append(value)


def signed(out, value):
    varint(out, value * 2 if value >= 0 else -value * 2 - 1)


def write_points(out, points, x, y, size, ring=False):
    """Writes the points in cell units, or returns False when nothing is left of the shape."""
    scale = UNITS / size
    cell = []
    for px, py in points:
        p = round((px - x * size) * scale), round((py - y * size) * scale)
        if not cell or cell[-1] != p:
            cell.append(p)
    if ring and len(cell) > 1 and cell[0] == cell[-1]:
        cell.pop()
    if len(cell) < (3 if ring else 2):
        return False
    varint(out, len(cell))
    last_x = last_y = 0
    for px, py in cell:
        signed(out, px - last_x)
        signed(out, py - last_y)
        last_x, last_y = px, py
    return True


def encode(job):
    zoom, x, y, land, areas, roads, places = job
    size = WORLD >> zoom
    unit = size / UNITS
    names = {}

    def name_index(text):
        return names.setdefault(text, len(names))

    area_bytes, area_count = bytearray(), 0
    shapes = ([] if isinstance(land, str) else [(land, LAND)]) + sorted(areas, key=lambda a: a[1])
    for geometry, kind in shapes:
        simple = polygons(shapely.simplify(geometry, unit, preserve_topology=True))
        body, rings = bytearray(), 0
        for polygon in simple.geoms:
            for ring in [polygon.exterior, *polygon.interiors]:
                rings += write_points(body, ring.coords, x, y, size, ring=True)
        if rings:
            varint(area_bytes, kind)
            varint(area_bytes, rings)
            area_bytes += body
            area_count += 1

    # Joining the pieces of a road makes the file smaller and leaves room for its name.
    groups = defaultdict(list)
    for line, road, name in roads:
        groups[road, name].extend(p for p in shapely.get_parts(line) if p.geom_type == "LineString")
    road_bytes, road_count = bytearray(), 0
    for (road, name), lines in sorted(groups.items(), key=lambda g: g[0]):
        merged = shapely.line_merge(shapely.MultiLineString(lines))
        for line in shapely.get_parts(shapely.simplify(merged, unit, preserve_topology=False)):
            body = bytearray()
            if not write_points(body, line.coords, x, y, size):
                continue
            varint(road_bytes, road)
            varint(road_bytes, name_index(name) + 1 if name else 0)
            road_bytes += body
            road_count += 1

    place_bytes = bytearray()
    for px, py, rank, name in sorted(places, key=lambda p: p[2]):
        varint(place_bytes, rank)
        varint(place_bytes, name_index(name))
        signed(place_bytes, int((px - x * size) / unit))
        signed(place_bytes, int((py - y * size) / unit))

    if not (area_count or road_count or places):
        return zoom, x, y, b""
    out = bytearray()
    varint(out, len(names))
    for name in names:
        raw = name.encode()
        varint(out, len(raw))
        out += raw
    varint(out, area_count)
    out += area_bytes
    varint(out, road_count)
    out += road_bytes
    varint(out, len(places))
    out += place_bytes
    return zoom, x, y, zlib.compress(bytes(out), 9)


def main(pbf, poly, land_path, target):
    date = osmium.io.Reader(pbf).header().get("osmosis_replication_timestamp")[:10]
    outline = read_poly(poly)
    west, south, east, north = outline.bounds
    bounds = west - 1, south - 1, east + 1, north + 1
    mapped = project_geometry(outline)
    shapely.prepare(mapped)
    print("land", flush=True)
    land = spread_land(read_land(land_path, bounds), bounds)
    print("osm", flush=True)
    roads, areas, places = read_osm(pbf)
    print(f"{len(roads)} roads, {len(areas)} areas, {len(places)} places", flush=True)

    indexes, blobs, position = [], [], 0
    with Pool() as pool:
        for zoom, highest, rank, smallest in LEVELS:
            size = WORLD >> zoom
            cell_roads = spread_lines(roads, zoom, highest)
            cell_areas = spread_areas(areas, zoom, smallest)
            cell_places = defaultdict(list)
            for place in places:
                if place[2] <= rank:
                    cell_places[int(place[0] // size), int(place[1] // size)].append(place)
            keys = {(x, y) for z, x, y in land if z == zoom}
            keys |= cell_roads.keys() | cell_areas.keys() | cell_places.keys()
            jobs = (
                (zoom, x, y, land.get((zoom, x, y), "land"), cell_areas.get((x, y), []),
                 cell_roads.get((x, y), []), cell_places.get((x, y), []))
                for x, y in sorted(keys)
            )
            index, level_bytes = [], 0
            for _, x, y, blob in pool.imap(encode, jobs, chunksize=64):
                sea = land.get((zoom, x, y), "land") != "land"
                inside = shapely.intersects(mapped, box(*window_of(x, y, size)))
                if not blob and not sea and not inside:
                    continue
                index.append((x << 16 | y, position, len(blob), sea | inside << 1))
                blobs.append(blob)
                position += len(blob)
                level_bytes += len(blob)
            indexes.append((zoom, index))
            print(f"level {zoom}: {len(index)} cells, {level_bytes / 1e6:.1f} MB", flush=True)

    header_size = 4 + 1 + 10 + 1 + 9 * len(indexes)
    start = header_size + sum(16 * len(index) for _, index in indexes)
    with open(target, "wb") as out:
        out.write(b"CMAP" + bytes([VERSION]) + date.encode() + bytes([len(indexes)]))
        at = header_size
        for zoom, index in indexes:
            out.write(struct.pack(">BII", zoom, len(index), at))
            at += 16 * len(index)
        for _, index in indexes:
            for key, offset, length, flags in index:
                out.write(struct.pack(">IIII", key, start + offset, length, flags))
        for blob in blobs:
            out.write(blob)
    print(f"{target}: {(start + position) / 1e6:.1f} MB, data of {date}")


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    main(*sys.argv[1:])
