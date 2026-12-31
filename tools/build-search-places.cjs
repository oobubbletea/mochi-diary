// node tools/build-search-places.cjs CN.txt map-features.db new-output.db
const fs = require('node:fs');
const readline = require('node:readline');
const { DatabaseSync } = require('node:sqlite');
const [china, features, output] = process.argv.slice(2);
if (!output || fs.existsSync(output)) throw Error('Provide two inputs and a new destination.');
async function build() {
    const db = new DatabaseSync(output);
    db.exec('CREATE TABLE feature(region TEXT,name TEXT,category TEXT,address TEXT,keywords TEXT,lat INTEGER,lon INTEGER); BEGIN');
    const add = db.prepare("INSERT INTO feature VALUES('cn',?,?, '',?,?,?)");
    const types = {RSTN:'轨道交通', PK:'山峰', PRK:'公园', SCH:'学校', BDG:'桥梁', AIRP:'机场', TMPL:'寺庙', HSP:'医院', RSV:'水库', LK:'湖泊', MT:'山峰', PPLA4:'乡镇', PPLX:'居民区'};
    for await (const line of readline.createInterface({input:fs.createReadStream(china), crlfDelay:Infinity})) {
        const row = line.split('\t');
        const category = types[row[7]];
        if (!category) continue;
        const names = [...new Set([row[1], ...row[3].split(',')].filter(s => /^[\p{Script=Han}·]{2,}$/u.test(s)))];
        if (names.length) add.run(names[0],category,names.join(' '),Math.round(+row[4]*1e6),Math.round(+row[5]*1e6));
    }
    db.prepare('ATTACH DATABASE ? AS maps').run(features);
    db.exec(`INSERT INTO feature SELECT region,name,category,address,keywords,lat,lon FROM maps.feature
      WHERE region='asia/china/guangdong.map' AND (category IN ('轨道交通','餐饮','景点','商店')
        OR (category IN ('地点','建筑') AND (name LIKE '%公园' OR name LIKE '%广场' OR name LIKE '%商场' OR name LIKE '%中心' OR name LIKE '%天地' OR name LIKE '%学校' OR name LIKE '%大学' OR name LIKE '%医院')))
      GROUP BY region,name,category,round(lat/500.0),round(lon/500.0);
      CREATE INDEX feature_region ON feature(region); COMMIT`);
    console.log(db.prepare('SELECT region,count(*) n FROM feature GROUP BY region').all());
    db.close();
}
build().catch(error=>{console.error(error);process.exitCode=1});
