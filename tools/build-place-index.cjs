// Usage: node tools/build-place-index.cjs <CHN-ADM3.geojson> <CN.txt> <cities15000.txt> <new output.db>
const fs = require('node:fs');
const readline = require('node:readline');
const { DatabaseSync } = require('node:sqlite');
const [boundaries, china, cities, destination] = process.argv.slice(2);
if (!destination || fs.existsSync(destination)) throw Error('Supply three input files and a new output path.');
const han = /^[\p{Script=Han}·]+$/u;
const key = name => name.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^a-z]/g, '');
const englishSuffix = /\s+(autonomous (county|banner)|county|city|district|banner|municipality)$/i;
const pinyinSuffix = /\s+(zizhixian|zi zhi xian|xian|shi|qu|qi|xianji shi)$/i;

function chineseName(row, suffix) {
    const names = [row[1], ...row[3].split(',')].filter(s => han.test(s));
    return names.find(s => suffix.test(s)) || names[0];
}
async function eachRecord(file, callback) {
    const lines = readline.createInterface({ input: fs.createReadStream(file), crlfDelay: Infinity });
    for await (const line of lines) callback(line.split('\t'));
}
function bounds(ring) {
    let west = Infinity, south = Infinity, east = -Infinity, north = -Infinity;
    for (const [x, y] of ring) {
        west = Math.min(west,x); south = Math.min(south,y);
        east = Math.max(east,x); north = Math.max(north,y);
    }
    return [west,south,east,north];
}
function inside(ring, x, y) {
    let hit = false;
    for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
        const [ax,ay] = ring[i], [bx,by] = ring[j];
        if ((ay > y) !== (by > y) && x < (bx-ax)*(y-ay)/(by-ay)+ax) hit = !hit;
    }
    return hit;
}
// Remove near-collinear vertices within roughly 30 metres, keeping polygon holes.
function simplify(points) {
    const keep = new Set([0, points.length-1]);
    function visit(first,last) {
        const [x,y] = points[first], dx = points[last][0]-x, dy = points[last][1]-y;
        const span = dx*dx+dy*dy;
        let best = 0.00025**2, split = -1;
        for (let k=first+1; k<last; k++) {
            const a = points[k][0]-x, b = points[k][1]-y;
            const t = span ? Math.max(0,Math.min(1,(a*dx+b*dy)/span)) : 0;
            const distance = (a-t*dx)**2+(b-t*dy)**2;
            if (distance>best) { best=distance; split=k; }
        }
        if (split>=0) { keep.add(split); visit(first,split); visit(split,last); }
    }
    visit(0,points.length-1);
    const reduced = [...keep].sort((a,b)=>a-b).map(k=>points[k]);
    return reduced.length>=4 ? reduced : points;
}
async function build() {
    const db = new DatabaseSync(destination);
    db.exec('PRAGMA page_size=4096; CREATE TABLE district(west REAL,south REAL,east REAL,north REAL,label TEXT,rings BLOB); CREATE TABLE city(lat REAL,lon REAL,name TEXT); BEGIN');
    const addDistrict = db.prepare('INSERT INTO district VALUES(?,?,?,?,?,?)');
    const addCity = db.prepare('INSERT INTO city VALUES(?,?,?)');
    const counties = [], parents = new Map();
    await eachRecord(china, r => {
        if (r[6] !== 'A') return;
        const name = chineseName(r, /[市县区旗州盟镇區縣]$/);
        if (!name) return;
        if (r[7] === 'ADM2' || r[7] === 'ADM1') {
            parents.set(r[10]+'/'+(r[7] === 'ADM2' ? r[11] : ''), name);
        }
        if (r[7] === 'ADM3') counties.push({ name, parent: r[10]+'/'+r[11],
            x: +r[5], y: +r[4], key: key(r[1].replace(pinyinSuffix,'')) });
    });
    const shapes = JSON.parse(fs.readFileSync(boundaries)).features;
    for (const {properties,geometry} of shapes) {
        const polys = geometry.type === 'Polygon' ? [geometry.coordinates] : geometry.coordinates;
        const shapeKey = key(properties.shapeName.replace(englishSuffix,''));
        let match;
        for (const poly of polys) {
            const [w,s,e,n] = bounds(poly[0]);
            const contained = counties.filter(p => p.x>=w && p.x<=e && p.y>=s && p.y<=n &&
                inside(poly[0],p.x,p.y) && !poly.slice(1).some(hole=>inside(hole,p.x,p.y)));
            match = contained.find(p => p.key === shapeKey) ||
                contained.find(p => p.key.length>=3 && (shapeKey.startsWith(p.key) || p.key.startsWith(shapeKey) && shapeKey.length>=3));
            if (match) break;
        }
        if (!match) continue;
        const parent = parents.get(match.parent) || parents.get(match.parent.split('/')[0]+'/');
        const label = [parent, match.name].filter((value,index,arr)=>value && arr.indexOf(value)===index).join(' · ');
        for (const poly of polys) {
            const chunks = [];
            for (const ring of poly) {
                const pts = simplify(ring);
                const blob = Buffer.alloc(4+8*pts.length);
                blob.writeInt32LE(pts.length);
                pts.forEach(([x,y],i)=>{ blob.writeInt32LE(Math.round(x*100000),4+i*8); blob.writeInt32LE(Math.round(y*100000),8+i*8); });
                chunks.push(blob);
            }
            addDistrict.run(...bounds(poly[0]),label,Buffer.concat(chunks));
        }
    }
    await eachRecord(cities, r => {
        if (r[6] !== 'P') return;
        const name = chineseName(r, /市$/) || r[1];
        if (name) addCity.run(+r[4],+r[5],name);
    });
    db.exec('CREATE INDEX city_lat ON city(lat); COMMIT');
    console.log(db.prepare('SELECT count(*) polygons,count(distinct label) labels FROM district').get(), db.prepare('SELECT count(*) cities FROM city').get());
    db.close();
}
build().catch(e=>{console.error(e);process.exitCode=1;});

