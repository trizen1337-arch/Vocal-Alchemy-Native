// The filter in front of the open rooms for under 18 (src/youngWords.js).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { unfit, rude } from '../src/youngWords.js';

test('talk about music goes through', () => {
  for (const s of ['Need a hook for this, anyone?', '140 bpm, 16 bars, F minor', 'That snare is crazy', "I'm 8 bars in and stuck", 'the signal is too hot, turn the gain down', 'put a snap on the 2 and 4', 'who wants to write verse two with me', 'I passed the class', 'check the second take at 1:25', 'bass is too loud', 'this one is for my grandma', 'grass', '¿Quién tiene un beat?']) {
    assert.equal(unfit(s), null, s);
  }
});
test('ways out of the room are left out', () => {
  for (const s of ['https://x.y/z', 'go to mysite.com', 'mysite . com', '@kay', 'my ig is kay', 'add me on snap', 'd i s c o r d kay', 'd.i.s.c.0.r.d', 'call 555 123 4567', '5551234567', 'five five five one two three four', 'hmu', 'DM me', 'dms open', 'text me', 'my number is', 'got whatsapp?', "what's your email"]) assert.match(unfit(s) ?? '', /other apps/, s);
});
test('who and where somebody is stays out, asked or told', () => {
  for (const s of ["I'm 14", 'im fourteen', '15 yo here', 'how old are you', 'How old r u', 'asl?', 'what school do you go to', 'where do you live', 'where u from', 'i live in Detroit', 'send me a pic', 'send pics', 'wanna meet up', 'are you home alone', "don't tell your mom", 'our secret', 'got a girlfriend? my girlfriend left', 'im in 9th grade', 'parents are asleep', 'pic of you']) assert.match(unfit(s) ?? '', /how old/, s);
});
test('explicit and hateful words stay out, dressed up too', () => {
  for (const s of ['fuck this', 'f*ck this', 'fuuuck', 'sh1t', 'b1tch', 'kys', 'send nudes', 'sexy', 'p0rn', 'smoke weed', 'i want to die']) assert.ok(unfit(s), s);
  for (const s of ['Moon Boots', '4:20 AM', 'Class of 99', 'Cocktail Hour', 'Assassin', 'Hancock Street']) assert.equal(rude(s), false, s);
});
test('letters that only look like letters are refused', () => {
  for (const s of ['𝓱𝓮𝔂', 'he\u200by', '🄷🄴🅈']) assert.ok(unfit(s), s);
});
