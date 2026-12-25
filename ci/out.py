import glob,io,base64
from PIL import Image
for f in sorted(glob.glob('shots/*.png')):
    try: im=Image.open(f).convert('RGB')
    except Exception as e: print('BAD',f,e); continue
    im.thumbnail((1100,1100)); b=io.BytesIO(); im.save(b,'JPEG',quality=60)
    s=base64.b64encode(b.getvalue()).decode()
    for i in range(0,len(s),4000): print(f'SHOT|{f[6:-4]}|{s[i:i+4000]}')
