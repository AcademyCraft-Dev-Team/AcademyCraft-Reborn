import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

// Export every keyframe and the authored rig; vanilla supplies skin and equipment.
const input = process.argv[2];
if (!input) throw new Error('Usage: node tools/animation/export-wing-flight.mjs <player.bbmodel>');
const source = JSON.parse(await readFile(input, 'utf8'));
if (source.meta?.model_format !== 'geckolib_model') throw new Error('Expected a GeckoLib bbmodel');
const groups = new Map(source.groups.map(group => [group.uuid, group]));
const bones = [];
function visit(node, parent) {
    if (typeof node === 'string') return;
    const group = groups.get(node.uuid);
    if (!group) throw new Error(`Missing bone ${node.uuid}`);
    const bone = { name: group.name, pivot: group.origin, rotation: group.rotation };
    if (parent) bone.parent = parent;
    bones.push(bone);
    for (const child of node.children ?? []) visit(child, group.name);
}
for (const root of source.outliner) visit(root);

const animations = {};
for (const animation of source.animations) {
    const channels = {};
    for (const animator of Object.values(animation.animators)) {
        if (!animator.keyframes?.length) continue;
        const transforms = {};
        for (const key of [...animator.keyframes].sort((left, right) => left.time - right.time)) {
            if (!['rotation', 'position', 'scale'].includes(key.channel)) {
                throw new Error(`Unsupported channel ${key.channel}`);
            }
            if (key.interpolation !== 'linear' || key.data_points.length !== 1) {
                throw new Error(`Unsupported interpolation in ${animation.name}/${animator.name}`);
            }
            const point = key.data_points[0];
            const values = ['x', 'y', 'z'].map(axis => Number(point[axis]));
            if (values.some(value => !Number.isFinite(value))) throw new Error('Expected numeric keyframe');
            const time = Number.isInteger(key.time) ? `${key.time}.0` : String(key.time);
            (transforms[key.channel] ??= {})[time] = values;
        }
        channels[animator.name] = transforms;
    }
    animations[animation.name] = {
        loop: animation.loop === 'loop', animation_length: animation.length, bones: channels,
    };
}

const project = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const resources = path.join(project, 'src/main/resources/assets/academy/geckolib');
const geometry = {
    format_version: '1.12.0',
    'minecraft:geometry': [{
        description: {
            identifier: 'geometry.wing_flight', texture_width: source.resolution.width,
            texture_height: source.resolution.height,
            visible_bounds_width: 4, visible_bounds_height: 4, visible_bounds_offset: [0, 1, 0],
        },
        bones,
    }],
};
for (const [directory, filename, content] of [
    ['models/entity', 'wing_flight.geo.json', geometry],
    ['animations/entity', 'wing_flight.animation.json', { format_version: '1.8.0', animations }],
]) {
    await mkdir(path.join(resources, directory), { recursive: true });
    await writeFile(path.join(resources, directory, filename), JSON.stringify(content, null, 2) + '\n');
}
console.log(`Exported ${bones.length} bones and ${Object.keys(animations).length} animations`);
