'use strict';
// Block and item definitions.

// Texture layers (one 128x128 layer each in a texture array).
const L = {
  STONE: 0, DIRT: 1, GRASS_TOP: 2, GRASS_SIDE: 3, SAND: 4, GRAVEL: 5, LOG_SIDE: 6, LOG_TOP: 7,
  LEAVES: 8, PLANKS: 9, COBBLE: 10, GLASS: 11, SNOW: 12, SNOW_SIDE: 13, BEDROCK: 14, TALLGRASS: 15,
  FLOWER_R: 16, FLOWER_Y: 17, COAL_ORE: 18, IRON_ORE: 19, CLAY: 20, BRICKS: 21, SANDSTONE_TOP: 22,
  SANDSTONE_SIDE: 23, STONEBRICK: 24, TORCH: 25, PINE_LOG: 26, PINE_LEAVES: 27, WATER: 28, FERN: 29,
  PINE_TOP: 30, COUNT: 31,
};

const B = {
  AIR: 0, STONE: 1, DIRT: 2, GRASS: 3, SAND: 4, WATER: 5, LOG: 6, LEAVES: 7, GRAVEL: 8, COAL_ORE: 9,
  IRON_ORE: 10, PLANKS: 11, COBBLE: 12, GLASS: 13, SNOW: 14, BEDROCK: 15, TALLGRASS: 16, FLOWER_R: 17,
  FLOWER_Y: 18, CLAY: 19, BRICKS: 20, SANDSTONE: 21, TORCH: 22, STONEBRICK: 23, PINE_LOG: 24,
  PINE_LEAVES: 25, FERN: 26,
};
const ITEM_COAL = 100, ITEM_MEAT = 101, ITEM_COOKED = 102, ITEM_SPEAR = 103, ITEM_FISH = 104, ITEM_COOKED_FISH = 105;

// Mesh kinds (also read by the shaders).
const K_CUBE = 0, K_LEAVES = 1, K_PLANT = 2, K_WATER = 3, K_GLASS = 4, K_TORCH = 5;

const BLOCKS = [];
function defBlock(id, o) {
  BLOCKS[id] = Object.assign({
    id, name: '', opaque: true, solid: true, kind: K_CUBE, top: 0, side: 0, bottom: 0,
    hard: 1, drop: id, tint: false, falls: false, light: 0, sound: 'stone', atten: 15,
  }, o);
}
defBlock(B.AIR, { name: 'Air', opaque: false, solid: false, kind: -1, atten: 0, drop: 0 });
defBlock(B.STONE, { name: 'Stone', top: L.STONE, side: L.STONE, bottom: L.STONE, hard: 3.0, drop: B.COBBLE });
defBlock(B.DIRT, { name: 'Dirt', top: L.DIRT, side: L.DIRT, bottom: L.DIRT, hard: 0.6, sound: 'dirt' });
defBlock(B.GRASS, { name: 'Grass', top: L.GRASS_TOP, side: L.GRASS_SIDE, bottom: L.DIRT, hard: 0.7, drop: B.DIRT, tint: true, sound: 'grass' });
defBlock(B.SAND, { name: 'Sand', top: L.SAND, side: L.SAND, bottom: L.SAND, hard: 0.5, falls: true, sound: 'sand' });
defBlock(B.WATER, { name: 'Water', opaque: false, solid: false, kind: K_WATER, top: L.WATER, side: L.WATER, bottom: L.WATER, hard: -1, atten: 2, drop: 0, sound: 'water' });
defBlock(B.LOG, { name: 'Oak Log', top: L.LOG_TOP, side: L.LOG_SIDE, bottom: L.LOG_TOP, hard: 2.2, sound: 'wood' });
defBlock(B.LEAVES, { name: 'Oak Leaves', opaque: false, kind: K_LEAVES, top: L.LEAVES, side: L.LEAVES, bottom: L.LEAVES, hard: 0.25, tint: true, atten: 1, drop: 0, sound: 'leaves' });
defBlock(B.GRAVEL, { name: 'Gravel', top: L.GRAVEL, side: L.GRAVEL, bottom: L.GRAVEL, hard: 0.7, falls: true, sound: 'gravel' });
defBlock(B.COAL_ORE, { name: 'Coal Ore', top: L.COAL_ORE, side: L.COAL_ORE, bottom: L.COAL_ORE, hard: 3.5, drop: ITEM_COAL });
defBlock(B.IRON_ORE, { name: 'Iron Ore', top: L.IRON_ORE, side: L.IRON_ORE, bottom: L.IRON_ORE, hard: 4.0 });
defBlock(B.PLANKS, { name: 'Planks', top: L.PLANKS, side: L.PLANKS, bottom: L.PLANKS, hard: 2.0, sound: 'wood' });
defBlock(B.COBBLE, { name: 'Cobblestone', top: L.COBBLE, side: L.COBBLE, bottom: L.COBBLE, hard: 2.8 });
defBlock(B.GLASS, { name: 'Glass', opaque: false, kind: K_GLASS, top: L.GLASS, side: L.GLASS, bottom: L.GLASS, hard: 0.35, atten: 0, drop: 0, sound: 'glass' });
defBlock(B.SNOW, { name: 'Snow', top: L.SNOW, side: L.SNOW_SIDE, bottom: L.DIRT, hard: 0.4, sound: 'snow' });
defBlock(B.BEDROCK, { name: 'Bedrock', top: L.BEDROCK, side: L.BEDROCK, bottom: L.BEDROCK, hard: -1 });
defBlock(B.TALLGRASS, { name: 'Tall Grass', opaque: false, solid: false, kind: K_PLANT, top: L.TALLGRASS, side: L.TALLGRASS, bottom: L.TALLGRASS, hard: 0, tint: true, atten: 0, drop: 0, sound: 'grass' });
defBlock(B.FLOWER_R, { name: 'Poppy', opaque: false, solid: false, kind: K_PLANT, top: L.FLOWER_R, side: L.FLOWER_R, bottom: L.FLOWER_R, hard: 0, atten: 0, sound: 'grass' });
defBlock(B.FLOWER_Y, { name: 'Buttercup', opaque: false, solid: false, kind: K_PLANT, top: L.FLOWER_Y, side: L.FLOWER_Y, bottom: L.FLOWER_Y, hard: 0, atten: 0, sound: 'grass' });
defBlock(B.CLAY, { name: 'Clay', top: L.CLAY, side: L.CLAY, bottom: L.CLAY, hard: 0.6, sound: 'dirt' });
defBlock(B.BRICKS, { name: 'Bricks', top: L.BRICKS, side: L.BRICKS, bottom: L.BRICKS, hard: 3.0 });
defBlock(B.SANDSTONE, { name: 'Sandstone', top: L.SANDSTONE_TOP, side: L.SANDSTONE_SIDE, bottom: L.SANDSTONE_TOP, hard: 1.6 });
defBlock(B.TORCH, { name: 'Torch', opaque: false, solid: false, kind: K_TORCH, top: L.TORCH, side: L.TORCH, bottom: L.TORCH, hard: 0, light: 14, atten: 0, sound: 'wood' });
defBlock(B.STONEBRICK, { name: 'Stone Bricks', top: L.STONEBRICK, side: L.STONEBRICK, bottom: L.STONEBRICK, hard: 3.0 });
defBlock(B.PINE_LOG, { name: 'Pine Log', top: L.PINE_TOP, side: L.PINE_LOG, bottom: L.PINE_TOP, hard: 2.2, sound: 'wood' });
defBlock(B.PINE_LEAVES, { name: 'Pine Needles', opaque: false, kind: K_LEAVES, top: L.PINE_LEAVES, side: L.PINE_LEAVES, bottom: L.PINE_LEAVES, hard: 0.25, atten: 1, drop: 0, sound: 'leaves' });
defBlock(B.FERN, { name: 'Fern', opaque: false, solid: false, kind: K_PLANT, top: L.FERN, side: L.FERN, bottom: L.FERN, hard: 0, tint: true, atten: 0, drop: 0, sound: 'grass' });

const NBLOCK = BLOCKS.length;
// Flat lookup tables for the hot loops.
const OPAQUE = new Uint8Array(256), SOLID = new Uint8Array(256), ATTEN = new Uint8Array(256),
  EMIT = new Uint8Array(256), KIND = new Int8Array(256).fill(-1), AOCC = new Uint8Array(256),
  REPLACEABLE = new Uint8Array(256);
for (const b of BLOCKS) {
  OPAQUE[b.id] = b.opaque ? 1 : 0; SOLID[b.id] = b.solid ? 1 : 0; ATTEN[b.id] = b.atten;
  EMIT[b.id] = b.light; KIND[b.id] = b.kind;
  AOCC[b.id] = (b.opaque || b.kind === K_LEAVES) ? 1 : 0;
}
REPLACEABLE[B.AIR] = REPLACEABLE[B.WATER] = REPLACEABLE[B.TALLGRASS] = REPLACEABLE[B.FERN] = 1;

const ITEMS = {}; // non-block items
ITEMS[ITEM_COAL] = { id: ITEM_COAL, name: 'Coal' };
ITEMS[ITEM_MEAT] = { id: ITEM_MEAT, name: 'Raw Meat', heal: 2 };
ITEMS[ITEM_COOKED] = { id: ITEM_COOKED, name: 'Cooked Meat', heal: 7 };
ITEMS[ITEM_SPEAR] = { id: ITEM_SPEAR, name: 'Stone Spear', damage: 5 };
ITEMS[ITEM_FISH] = { id: ITEM_FISH, name: 'Raw Fish', heal: 1 };
ITEMS[ITEM_COOKED_FISH] = { id: ITEM_COOKED_FISH, name: 'Cooked Fish', heal: 5 };
const ITEM_IDS = Object.keys(ITEMS).map(Number);
function itemName(id) { return id >= 100 ? ITEMS[id].name : BLOCKS[id].name; }
function isPlaceable(id) { return id > 0 && id < 100 && id !== B.WATER; }

// Survival crafting: ingredients -> result.
const RECIPES = [
  { out: B.PLANKS, n: 4, need: [[B.LOG, 1]] },
  { out: B.PLANKS, n: 4, need: [[B.PINE_LOG, 1]] },
  { out: B.TORCH, n: 4, need: [[ITEM_COAL, 1], [B.PLANKS, 1]] },
  { out: B.GLASS, n: 1, need: [[B.SAND, 1], [ITEM_COAL, 1]] },
  { out: B.STONE, n: 1, need: [[B.COBBLE, 1], [ITEM_COAL, 1]] },
  { out: B.STONEBRICK, n: 1, need: [[B.STONE, 1]] },
  { out: B.BRICKS, n: 1, need: [[B.CLAY, 1], [ITEM_COAL, 1]] },
  { out: B.SANDSTONE, n: 1, need: [[B.SAND, 4]] },
  { out: ITEM_SPEAR, n: 1, need: [[B.PLANKS, 1], [B.COBBLE, 1]] },
  { out: ITEM_COOKED, n: 1, need: [[ITEM_MEAT, 1], [ITEM_COAL, 1]] },
  { out: ITEM_COOKED_FISH, n: 1, need: [[ITEM_FISH, 1], [ITEM_COAL, 1]] },
];

// Order in the creative inventory.
const CREATIVE_LIST = [B.GRASS, B.DIRT, B.STONE, B.COBBLE, B.STONEBRICK, B.BRICKS, B.PLANKS, B.LOG,
  B.PINE_LOG, B.LEAVES, B.PINE_LEAVES, B.GLASS, B.SAND, B.SANDSTONE, B.GRAVEL, B.CLAY, B.SNOW,
  B.COAL_ORE, B.IRON_ORE, B.BEDROCK, B.TORCH, B.TALLGRASS, B.FERN, B.FLOWER_R, B.FLOWER_Y,
  ITEM_SPEAR, ITEM_COOKED, ITEM_COOKED_FISH];
