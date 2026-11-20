import { createHash } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { gunzipSync, gzipSync, inflateRawSync, inflateSync } from 'node:zlib';

const [archivePath, auditPath] = process.argv.slice(2);
if (!archivePath || !auditPath) {
    throw new Error('Usage: node export_templates.mjs <restore-buildworld.zip> <audit.json>');
}

const audit = JSON.parse(readFileSync(auditPath, 'utf8'));
const archive = readFileSync(archivePath);
const sourceHash = '2a5df042ac80780dd2e1c66247ddaee516f4b36336a7a245747ff887bb84cea0';
if (audit.sha256 !== sourceHash || createHash('sha256').update(archive).digest('hex') !== sourceHash) {
    throw new Error('The room cuts and column seeds are calibrated to the audited buildworld backup.');
}

const regionFiles = new Map();
const end = archive.lastIndexOf(Buffer.from([0x50, 0x4b, 0x05, 0x06]));
let entry = archive.readUInt32LE(end + 16);
for (let i = 0; i < archive.readUInt16LE(end + 10); i++) {
    const nameLength = archive.readUInt16LE(entry + 28);
    const path = archive.toString('utf8', entry + 46, entry + 46 + nameLength);
    const region = /\/region\/(r\.-?\d+\.-?\d+\.mca)$/.exec(path);
    if (region) {
        const local = archive.readUInt32LE(entry + 42);
        const start = local + 30 + archive.readUInt16LE(local + 26) + archive.readUInt16LE(local + 28);
        const bytes = archive.subarray(start, start + archive.readUInt32LE(entry + 20));
        const method = archive.readUInt16LE(entry + 10);
        if (method !== 0 && method !== 8) throw new Error('Unsupported ZIP compression');
        regionFiles.set(region[1], method === 8 ? inflateRawSync(bytes) : bytes);
    }
    entry += 46 + nameLength + archive.readUInt16LE(entry + 30) + archive.readUInt16LE(entry + 32);
}

function readNbt(bytes) {
    let position = 0;
    const take = length => {
        const start = position;
        position += length;
        if (length < 0 || position > bytes.length) throw new Error('Truncated chunk NBT');
        return start;
    };
    const string = () => {
        const length = bytes.readUInt16BE(take(2));
        return bytes.toString('utf8', take(length), position);
    };
    function tag(type) {
        switch (type) {
            case 1: return bytes.readInt8(take(1));
            case 2: return bytes.readInt16BE(take(2));
            case 3: return bytes.readInt32BE(take(4));
            case 4: return bytes.readBigUInt64BE(take(8));
            case 5: return bytes.readFloatBE(take(4));
            case 6: return bytes.readDoubleBE(take(8));
            case 7: {
                const length = tag(3);
                return bytes.subarray(take(length), position);
            }
            case 8: return string();
            case 9: {
                const child = tag(1);
                return Array.from({ length: tag(3) }, () => tag(child));
            }
            case 10: {
                const compound = Object.create(null);
                for (let child = tag(1); child !== 0; child = tag(1)) {
                    compound[string()] = tag(child);
                }
                return compound;
            }
            case 11: return Array.from({ length: tag(3) }, () => tag(3));
            case 12: return Array.from({ length: tag(3) }, () => tag(4));
            default: throw new Error(`Unsupported NBT tag ${type}`);
        }
    }
    if (tag(1) !== 10) throw new Error('Expected an NBT compound');
    string();
    return tag(10);
}

const chunks = new Map();
function stateAt(x, y, z) {
    const cx = x >> 4;
    const cz = z >> 4;
    const key = `${cx},${cz}`;
    if (!chunks.has(key)) {
        const region = regionFiles.get(`r.${cx >> 5}.${cz >> 5}.mca`);
        const index = (cx & 31) + (cz & 31) * 32;
        const offset = (region.readUInt32BE(index * 4) >>> 8) * 4096;
        if (offset < 8192) throw new Error(`Missing source chunk ${key}`);
        const payload = region.subarray(offset + 5, offset + 4 + region.readUInt32BE(offset));
        const compression = region[offset + 4];
        if (![1, 2, 3].includes(compression)) throw new Error(`Unsupported chunk compression ${compression}`);
        const decoded = compression === 1 ? gunzipSync(payload) : compression === 2 ? inflateSync(payload) : payload;
        chunks.set(key, new Map(readNbt(decoded).sections.map(section => [section.Y, section.block_states])));
    }
    const section = chunks.get(key).get(y >> 4);
    if (!section) return undefined;
    const { palette, data } = section;
    if (palette.length === 1) return palette[0];
    const bits = Math.max(4, Math.ceil(Math.log2(palette.length)));
    const perWord = Math.floor(64 / bits);
    const index = (x & 15) + (z & 15) * 16 + (y & 15) * 256;
    const paletteIndex = data[Math.floor(index / perWord)] >> BigInt((index % perWord) * bits);
    return palette[Number(paletteIndex & ((1n << BigInt(bits)) - 1n))];
}

const vanilla = name => ({ Name: `minecraft:${name}` });
const academy = name => ({ Name: `academy:${name}` });
const dark = academy('laboratory_dark_wall_panel');
const gray = academy('laboratory_gray_wall_panel');
const light = academy('laboratory_light_wall_panel');
const floorTile = vanilla('polished_deepslate');
const lamp = vanilla('pearlescent_froglight');
const air = vanilla('air');

function built(state, y) {
    const flatFloor = { '-64': 'bedrock', '-63': 'dirt', '-62': 'dirt', '-61': 'grass_block' };
    return state && !['minecraft:air', 'minecraft:cave_air', 'minecraft:void_air',
        `minecraft:${flatFloor[y]}`].includes(state.Name);
}

function sourceColumns(id, seed) {
    const [x0, y0, z0, x1, y1, z1] = audit.clusters[id - 1].bounds;
    const hasBuild = (x, z) => {
        if (x < x0 || x > x1 || z < z0 || z > z1) return false;
        for (let y = y0; y <= y1; y++) {
            if (built(stateAt(x, y, z), y)) return true;
        }
        return false;
    };
    if (!hasBuild(...seed)) throw new Error(`Source seed outside ruin ${id}`);
    const key = ([x, z]) => `${x},${z}`;
    const queue = [seed];
    const seen = new Set([key(seed)]);
    for (const [x, z] of queue) {
        for (let dz = -1; dz <= 1; dz++) {
            for (let dx = -1; dx <= 1; dx++) {
                const next = [x + dx, z + dz];
                if (seen.has(key(next)) || !hasBuild(...next)) continue;
                seen.add(key(next));
                queue.push(next);
            }
        }
    }
    if (queue.length !== audit.clusters[id - 1].columns) {
        throw new Error(`Source column count mismatch for ruin ${id}: ${queue.length}`);
    }
    return seen;
}

function cut(id, seed, transform) {
    const columns = sourceColumns(id, seed);
    return (x, y, z) => {
        const [sx, sy, sz] = transform(x, y, z);
        if (columns.has(`${sx},${sz}`)) {
            const state = stateAt(sx, sy, sz);
            if (built(state, sy)) return state;
        }
    };
}

// Only copy inert architectural states. The backup also contains furniture,
// fluids, block entities and ore blocks that need explicit treatment.
function trim(state, fallback) {
    if (!state) return fallback;
    if (/^academy:laboratory_.*(?:wall_panel|bricks|grate)$/.test(state.Name) ||
        /^minecraft:(?:(?:light_gray|gray|white|black)_concrete|(?:black_stained|tinted)_glass|polished_blackstone|(?:polished_)?deepslate|deepslate_bricks|cyan_terracotta|polished_basalt|white_stained_glass_pane)$/.test(state.Name)) {
        return state;
    }
    if (state.Name === 'minecraft:iron_block') return light;
    if (state.Name === 'minecraft:diamond_block' || state.Name === 'minecraft:redstone_block') return gray;
    return fallback;
}

const rooms = [];
function room(name, id, size, floor, source, profile = () => true) {
    const [width, height, depth] = size;
    const states = new Map();
    const middle = width >> 1;
    const coords = (x, y, z) => `${x},${y},${z}`;
    const inside = (x, z) => x >= 0 && x < width && z >= 0 && z < depth && profile(x, z);
    const put = (x, y, z, state) => {
        if (x < 0 || x >= width || y < 0 || y >= height || z < 0 || z >= depth) {
            throw new Error(`Block outside ${name} at ${coords(x, y, z)}`);
        }
        if (state.Name === air.Name) states.delete(coords(x, y, z));
        else states.set(coords(x, y, z), state);
    };
    const get = (x, y, z) => states.get(coords(x, y, z));
    for (let z = 0; z < depth; z++) {
        const fy = floor(z);
        for (let x = 0; x < width; x++) {
            if (!inside(x, z)) continue;
            const edge = !inside(x - 1, z) || !inside(x + 1, z) || !inside(x, z - 1) || !inside(x, z + 1);
            const sourceFloor = trim(source(x, fy, z), floorTile);
            put(x, fy, z, /grate|pane/.test(sourceFloor.Name) ? floorTile : sourceFloor);
            if (z > 0 && floor(z - 1) < fy) put(x, fy - 1, z, floorTile);
            put(x, fy + 5, z, (z % 6 === 3 && x === middle) ? lamp : dark);
            if (edge) {
                for (let dy = 1; dy <= 4; dy++) {
                    const wall = trim(source(x, fy + dy, z), dy === 1 ? gray : dark);
                    put(x, fy + dy, z, wall.Name.endsWith('_pane') ? light : wall);
                }
            }
        }
    }
    const opening = (x, z, perpendicular = false) => {
        for (let offset = -1; offset <= 1; offset++) {
            const px = x + (perpendicular ? 0 : offset);
            const pz = z + (perpendicular ? offset : 0);
            for (let dy = 1; dy <= 3; dy++) put(px, floor(pz) + dy, pz, air);
            put(px, floor(pz) + 4, pz, dyLamp(offset));
        }
    };
    opening(middle, 0);
    const result = { name, id, size, width, depth, states, get, put, opening, inside, floor, middle };
    rooms.push(result);
    return result;
}

function dyLamp(offset) {
    return offset === 0 ? lamp : light;
}

const entrance = room('entrance', 17, [15, 6, 13], () => 0,
    cut(17, [18, 67], (x, y, z) => [12 + x, -1 + y, 61 + z]),
    (x, z) => Math.abs(x - 7) + Math.abs(z - 6) <= 9);
entrance.opening(entrance.middle, entrance.depth - 1);
for (const x of [3, 11]) {
    for (const z of [3, 9]) {
        entrance.put(x, 1, z, gray);
        entrance.put(x, 2, z, light);
    }
}

const hall = room('hall', 14, [9, 6, 17], () => 0,
    cut(14, [22, -12], (x, y, z) => [16 + z, -50 + y, -15 + x]));
hall.opening(hall.middle, hall.depth - 1);
for (const x of [0, 8]) {
    // The side sockets start sealed. Placement cuts either socket only when it has a room.
    for (let z = 7; z <= 9; z++) {
        for (let y = 1; y <= 3; y++) hall.put(x, y, z, gray);
    }
}

const coreSource = cut(13, [48, 20], (x, y, z) => [39 + x, -24 + y, 11 + z]);
const core = room('field', 13, [19, 10, 19], () => 4, coreSource,
    (x, z) => Math.abs(x - 9) + Math.abs(z - 9) <= 13);
core.opening(core.middle, core.depth - 1);
for (let z = 1; z < core.depth - 1; z++) {
    for (let x = 1; x < core.width - 1; x++) {
        const liquid = coreSource(x, 1, z);
        if (!core.inside(x, z) || liquid?.Name !== 'academy:imag_phase') continue;
        core.put(x, 4, z, vanilla('cyan_stained_glass'));
        core.put(x, 3, z, vanilla('cyan_stained_glass'));
        core.put(x, 2, z, lamp);
    }
}

const labSource = cut(8, [74, 43], (x, y, z) => [64 + x, -20 + y, 37 + z]);
const lab = room('dormitory', 8, [21, 6, 11], () => 0, labSource);
for (const x of [8, 12]) {
    for (const z of [1, 2, 6, 7, 8, 9]) {
        lab.put(x, 1, z, light);
        for (let y = 2; y <= 3; y++) {
            lab.put(x, y, z, trim(labSource(x, y, z), vanilla('white_stained_glass')));
        }
        lab.put(x, 4, z, dark);
    }
}
for (const x of [3, 7, 13, 17]) {
    lab.put(x, 0, 8, floorTile);
    lab.put(x, 5, 8, lamp);
    lab.put(x, 1, 9, light);
}

const observationSource = cut(9, [-16, 10], (x, y, z) => [-25 + x, -53 + y, 2 + z]);
const observation = room('observation', 9, [19, 6, 19], () => 0, observationSource);
for (let z = 3; z <= 15; z++) {
    for (let x = 3; x <= 15; x++) {
        const ring = Math.max(Math.abs(x - 9), Math.abs(z - 9));
        if (ring === 4 || ring === 6) observation.put(x, 0, z, vanilla('polished_blackstone'));
        if (ring === 2) observation.put(x, 0, z, vanilla('black_stained_glass'));
    }
}

const serviceSource = cut(12, [72, 110], (x, y, z) => [43 + x, -60 + y, 109 + z]);
const service = room('maintenance', 12, [19, 6, 20], () => 0, serviceSource);
for (let z = 2; z <= 17; z++) {
    for (let x = 1; x < 12; x++) {
        if (serviceSource(x, 0, z)?.Name !== 'minecraft:iron_block') continue;
        service.put(x, 0, z, gray);
        if (x <= 6) service.put(x, 1, z, light);
    }
}

const ramp = room('ramp', 15, [13, 8, 17], z => Number(z >= 5) + Number(z >= 11),
    cut(15, [19, 88], (x, y, z) => [13 + x, -1 + y, 78 + z]));
const stair = room('stair', 16, [9, 9, 13], z => Number(z >= 3) + Number(z >= 6) + Number(z >= 9),
    cut(16, [49, -5], (x, y, z) => [45 + x, -36 + y, -9 + z]));
for (const connector of [ramp, stair]) {
    connector.opening(connector.middle, connector.depth - 1);
    for (let z = 1; z < connector.depth; z++) {
        if (connector.floor(z) === connector.floor(z - 1)) continue;
        const block = connector === ramp ? 'polished_deepslate_stairs' : 'smooth_quartz_stairs';
        for (let x = connector.middle - 1; x <= connector.middle + 1; x++) {
            connector.put(x, connector.floor(z), z, {
                Name: `minecraft:${block}`,
                Properties: { facing: 'south', half: 'bottom', shape: 'straight', waterlogged: 'false' }
            });
        }
    }
}

// The structure-template format only needs strings, compounds, lists and ints here.
function integer(value, bytes = 4) {
    const buffer = Buffer.alloc(bytes);
    buffer.writeIntBE(value, 0, bytes);
    return buffer;
}

function string(value) {
    const bytes = Buffer.from(value, 'utf8');
    return Buffer.concat([integer(bytes.length, 2), bytes]);
}

const nbtInt = value => [3, integer(value)];
const nbtString = value => [8, string(value)];
const nbtList = (type, values) => [9, Buffer.concat([integer(type, 1), integer(values.length), ...values.map(value => value[1])])];
const nbtCompound = values => [10, Buffer.concat([
    ...Object.entries(values).flatMap(([name, [type, value]]) => [integer(type, 1), string(name), value]),
    integer(0, 1)
])];

function encode(module) {
    const palette = new Map();
    const blocks = [];
    for (const [key, state] of module.states) {
        const serialized = JSON.stringify(state);
        if (!palette.has(serialized)) palette.set(serialized, palette.size);
        blocks.push(nbtCompound({
            pos: nbtList(3, key.split(',').map(Number).map(nbtInt)),
            state: nbtInt(palette.get(serialized))
        }));
    }
    const paletteTags = [...palette.keys()].map(serialized => {
        const state = JSON.parse(serialized);
        const tags = { Name: nbtString(state.Name) };
        if (state.Properties) {
            tags.Properties = nbtCompound(Object.fromEntries(
                Object.entries(state.Properties).map(([key, value]) => [key, nbtString(value)])
            ));
        }
        return nbtCompound(tags);
    });
    const root = nbtCompound({
        DataVersion: nbtInt(audit.expectedDataVersion),
        size: nbtList(3, module.size.map(nbtInt)),
        palette: nbtList(10, paletteTags),
        blocks: nbtList(10, blocks),
        entities: nbtList(10, []),
        academy_source: nbtCompound({ sha256: nbtString(sourceHash), cluster: nbtInt(module.id) })
    });
    return gzipSync(Buffer.concat([integer(10, 1), string(''), root[1]]), { level: 9 });
}

const encoded = rooms.map(module => [module, encode(module)]);
const output = fileURLToPath(new URL('../../src/main/resources/data/academy/structure/imaginary_district/', import.meta.url));
mkdirSync(output, { recursive: true });
for (const [module, bytes] of encoded) {
    writeFileSync(join(output, `${module.name}.nbt`), bytes);
    console.log(`${module.name}: source ${module.id}, ${module.size.join('x')}, ${module.states.size} blocks`);
}
