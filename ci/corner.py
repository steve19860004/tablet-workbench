import subprocess,re
o=subprocess.run(['adb','shell','dumpsys','window','windows'],capture_output=True,text=True).stdout
i=o.find('工作台角落}'); m=re.search(r'frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]',o[i:]) if i>=0 else None
if m: l,t,r,b=map(int,m.groups()); print((l+r)//2,(t+b)//2)
else: print(0,0)
