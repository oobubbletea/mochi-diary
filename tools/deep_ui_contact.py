from pathlib import Path
import subprocess, io, os, sys
from PIL import Image, ImageDraw

sdk = os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT')
if not sdk and os.getenv('LOCALAPPDATA'):
    sdk = Path(os.environ['LOCALAPPDATA']) / 'Android' / 'Sdk'
binary = 'adb.exe' if os.name == 'nt' else 'adb'
adb = Path(sdk) / 'platform-tools' / binary if sdk else None
args = [str(adb) if adb and adb.is_file() else 'adb',
        '-P', os.getenv('ANDROID_ADB_SERVER_PORT', '5038'),
        '-s', os.getenv('ANDROID_SERIAL', 'emulator-5554')]
out = Path(__file__).resolve().parents[1] / 'build' / 'deep-ui-audit'
out.mkdir(parents=True, exist_ok=True)
names = subprocess.check_output(args + ['shell','run-as','com.localdiary.android','ls','cache']).decode().splitlines()
names = sorted(n for n in names if n.startswith('deep-ui-') and n.endswith('.png'))
if '--regression' in sys.argv:
    names=['revisit-topic.png','revisit-topic-editor.png','revisit-topic-picker.png','revisit-topic-search-empty.png','revisit-topic-delete.png','revisit-cover-picker.png','composer-photos.png','composer-sounds.png','composer-writing.png']
images = []
for n in names:
    raw = subprocess.check_output(args + ['exec-out','run-as','com.localdiary.android','cat',f'cache/{n}'])
    im = Image.open(io.BytesIO(raw)).convert('RGB')
    im.thumbnail((230,520))
    images.append((n,im.copy()))
for start in range(0,len(images),9):
    subset=images[start:start+9]
    sheet=Image.new('RGB',(750,1690),'#dedfe3')
    d=ImageDraw.Draw(sheet)
    for i,(name,im) in enumerate(subset):
        x=10+(i%3)*250;y=10+(i//3)*560
        sheet.paste(im,(x,y));d.text((x,y+525),name.removeprefix('deep-ui-').removesuffix('.png'),fill='black')
    file=out/('regression.jpg' if '--regression' in sys.argv else f'contact-{start//9+1}.jpg')
    sheet.save(file,quality=88)
    print(file)
