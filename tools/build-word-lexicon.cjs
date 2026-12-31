// Arguments: jieba dict.txt, Chinese Open WordNet wn-data-cmn.tab, Princeton WordNet 3.0 dict directory.
// Only the Simplified Chinese BMP word routes are compiled; other scripts use Android ICU.
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');
const crypto = require('node:crypto');
const input = fs.readFileSync(process.argv[2]);
if (crypto.createHash('sha256').update(input).digest('hex') !== '7197c3211ddd98962b036cdf40324d1ea2bfaa12bd028e68faa70111a88e12a8') {
    throw Error('Expected the jieba 0.42.1 dictionary');
}
// Lexicographer file numbers in Princeton WordNet 3.0's lexnames file.
const topicNouns = new Set([4, 5, 6, 8, 11, 12, 13, 15, 17, 18, 19, 20, 27]);
const senses = new Set();
for (const pos of ['noun', 'verb']) {
    const source = fs.readFileSync(path.join(process.argv[4], 'data.' + pos), 'utf8');
    for (const line of source.split('\n')) {
        const row = /^(\d{8}) (\d{2}) /.exec(line);
        if (row && (topicNouns.has(Number(row[2])) || Number(row[2]) === 37)) {
            senses.add(row[1] + '-' + pos[0]);
        }
    }
}
const topics = new Set();
for (const line of fs.readFileSync(process.argv[3], 'utf8').split(/\r?\n/)) {
    const [sense, type, word] = line.split('\t');
    if (type === 'cmn:lemma' && senses.has(sense)) topics.add(word);
}
const root = { children: new Map() };
let total = 0;
function insert(word, freq, tag = 'n') {
    let node = root;
    for (const ch of word) {
        if (!node.children.has(ch)) node.children.set(ch, { children: new Map() });
        node = node.children.get(ch);
    }
    node.freq = freq;
    // Keep named entities and nominal verbs distinct from ordinary nouns/verbs.
    const semanticTags = { ns: 'P', nr: 'R', nt: 'O', nz: 'T', vn: 'V' };
    node.tag = (semanticTags[tag] || tag).charCodeAt(0) | (topics.has(word) ? 128 : 0);
}
for (const line of input.toString('utf8').trim().split(/\r?\n/)) {
    const [word, freq, tag] = line.trim().split(/\s+/);
    if (!/^[\u3400-\u9fff]+$/.test(word)) continue;
    insert(word, Number(freq), tag);
    total += Number(freq);
}
// Common diary vocabulary and competing senses use the same scored routes.
for (const word of '拿铁 燕麦拿铁 生椰拿铁 香草拿铁 抹茶拿铁 丝绒拿铁 澳白 冷萃 桂花乌龙 茉莉奶绿 羽毛球馆 深圳湾公园'.split(' ')) insert(word, 500, 'nz');
for (const word of '铁勺 铁锅 铁铲 铁锤 铁桶 铁棍 铁钳'.split(' ')) insert(word, 3000);
// Breadth-first numbering keeps each node's children in one sorted contiguous range.
const nodes = [{ ch: 0, node: root }];
const rows = [];
for (let i = 0; i < nodes.length; i++) {
    const { ch, node } = nodes[i];
    rows.push([ch, nodes.length, node.freq || 0, node.tag || 0]);
    for (const key of [...node.children.keys()].sort()) {
        nodes.push({ ch: key.charCodeAt(0), node: node.children.get(key) });
    }
}
const buf = Buffer.alloc(8 + 11 * rows.length);
buf.writeUInt32BE(rows.length, 0);
buf.writeUInt32BE(total, 4);
rows.forEach(([ch, first, freq, tag], i) => {
    const at = 8 + i * 11;
    buf.writeUInt16BE(ch, at);
    buf.writeUInt32BE(first, at + 2);
    buf.writeUInt32BE(freq, at + 6);
    buf.writeUInt8(tag, at + 10);
});
fs.writeFileSync(path.join(__dirname, 'diary-words.bin'), zlib.gzipSync(buf, { level: 9 }));

