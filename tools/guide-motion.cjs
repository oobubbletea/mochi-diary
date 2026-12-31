// Convert the test renderer's vertical frame strips into looping GitHub previews.
const sharp = require('sharp');
const path = require('node:path');
const fs = require('node:fs/promises');
const {execFileSync} = require('node:child_process');

function pull(name) {
  const bytes = execFileSync(process.env.ADB || 'adb', [
    'exec-out', 'run-as', 'com.localdiary.android', 'cat', 'cache/show-' + name
  ], {maxBuffer: 16 * 1024 * 1024});
  if (bytes.length < 2 || bytes.readUInt16BE() !== (name.endsWith('.jpg') ? 0xffd8 : 0x8950))
    throw new Error('Missing or invalid showcase image: ' + name);
  return bytes;
}

async function main() {
  const root = process.argv[2];
  if (!root) throw new Error('Usage: node tools/guide-motion.cjs --pull | <frame-directory>');
  const dest = path.join(__dirname, '..', 'docs', 'showcase');
  await fs.mkdir(dest, {recursive:true});
  if (root === '--pull') {
    const pages = Array.from({length:12}, (_,i) => 'page' + (i+1) + '.jpg');
    for (const name of [...pages, 'holidays.jpg', 'years.jpg']) {
      const bytes = pull(name);
      const {width, height} = await sharp(bytes).metadata();
      if (pages.includes(name) && (width !== 1080 || height !== 2340))
        throw new Error('Unexpected screenshot size: ' + name);
      await fs.writeFile(path.join(dest,name), bytes);
    }
  }
  for (const name of ['typing','lamp','photos','rice','tea','rain']) {
    const source = sharp(root === '--pull' ? pull(name+'.png') : path.join(root, name+'.png'));
    const {data,info} = await source.removeAlpha().raw().toBuffer({resolveWithObject:true});
    const {width,height,channels} = info;
    if (width!==288 || height!==256*60) throw new Error('Unexpected frame size: '+name);
    const delay = Array.from({length:60}, (_,i) => i%3===2 ? 90 : 80);
    const out = path.join(dest, name+'.gif');
    await sharp(data, {raw:{width,height,channels,pageHeight:256}})
      .gif({loop:0,delay,colours:96,effort:6,dither:0,interFrameMaxError:3})
      .toFile(out);
    const check = await sharp(out,{animated:true}).metadata();
    if (!(check.pages>1 && check.pageHeight===256 && check.delay.reduce((a,b)=>a+b,0)===5000))
      throw new Error('Unexpected animation: '+name);
    console.log(name,check.pages,(await fs.stat(out)).size);
  }
}
main().catch(error => {console.error(error); process.exitCode=1;});
