"""Patch economyshop jar: mapping của repo dev bị lệch class_8710 <-> class_8711
(CustomPacketPayload). Server thật (intermediary chuẩn) kỳ vọng class_8711.
Thay byte-chuẩn 'class_8710' -> 'class_8711' trong mọi .class của jar (cùng độ dài)."""
import zipfile, shutil, sys

src = sys.argv[1]
tmp = src + '.patched'
count = 0
with zipfile.ZipFile(src, 'r') as zin, zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        if item.filename.endswith('.class'):
            n = data.count(b'class_8710')
            if n:
                data = data.replace(b'class_8710', b'class_8711')
                count += n
        zout.writestr(item, data)
shutil.move(tmp, src)
print(f'patched {count} refs in {src}')
