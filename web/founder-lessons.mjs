// Switches the picture lessons on in a built copy of the website, for the owner's acceptance build alone.
// In the source they stay off (docs/lessons.md). The file keeps its length, which the site's list of files goes by.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const root = process.argv[2];
if (!root) throw new Error('Which built site?');
const entry = JSON.parse(readFileSync(join(root, 'studio/assets.json'), 'utf8')).find(([path]) => path === 'lessons/lessons.json');
if (!entry) throw new Error('This site has no lessons');
const file = join(root, 'studio/a', entry[3], entry[0]), text = readFileSync(file, 'utf8'), on = text.replace('"on": false', '"on": true ');
if (on === text || on.length !== text.length || JSON.parse(on).on !== true) throw new Error('The switch is not where it was');
writeFileSync(file, on);
console.log('Lessons on in', file);
