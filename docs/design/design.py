from pathlib import Path
from xml.sax.saxutils import escape as E
import math,random
O=Path(__file__).parent
W,H=1440,900
bg='#121416'; nav='#1b1d20'; pane='#1e2225'; inset='#292e31'; edge='#373d40'; white='#eef1f2'; grey='#a6b0b5'; teal='#85cabe'; blue='#91b4e8'; amber='#e0b576'; lilac='#b4a3dd'; red='#e49b9b'
s=[]
def r(x,y,w,h,c=pane,rad=7,st=None):
 s.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rad}" fill="{c}"'+(f' stroke="{st}"' if st else '')+'/>')
def txt(x,y,t,z=14,c=white,b=400,a='start'):
 s.append(f'<text x="{x}" y="{y}" font-size="{z}" font-weight="{b}" fill="{c}" text-anchor="{a}">{E(str(t))}</text>')
def line(x,y,x2,y2,c=edge,w=1,dash=None):
 s.append(f'<line x1="{x}" y1="{y}" x2="{x2}" y2="{y2}" stroke="{c}" stroke-width="{w}"'+(f' stroke-dasharray="{dash}"' if dash else '')+'/>')
def circ(x,y,rad,c):s.append(f'<circle cx="{x}" cy="{y}" r="{rad}" fill="{c}"/>')
def path(d,c=teal,w=2,f='none'):s.append(f'<path d="{d}" stroke="{c}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round" fill="{f}"/>')
def copy(x,y,arr,z=14,c=grey,gap=23,b=400):
 for i,t in enumerate(arr):txt(x,y+i*gap,t,z,c,b)
def icon(x,y,k,c=grey):
 d={'Today':'M0 3 H17 V17 H0 Z M0 7 H17 M4 0 V5 M13 0 V5','Devices':'M0 1 H13 V11 H0 Z M3 15 H10 M6.5 11 V15 M16 4 H21 V16 H16 Z','Activity & resources':'M0 16 H19 M0 16 V1 M2 10 L6 5 L10 12 L15 2 L19 8','Places':'M9 17 C2 10 1 6 4 3 C7 0 12 0 15 3 C19 7 15 12 9 17 Z M9 4 A3 3 0 1 0 9 10 A3 3 0 1 0 9 4','Spending':'M0 4 H19 V16 H0 Z M2 1 H16 V4 M11 8 H19 V12 H11 Z','Media':'M0 1 H19 V16 H0 Z M7 5 L13 9 L7 13 Z','Journal':'M1 1 H17 V17 H1 Z M4 1 V17 M7 5 H14 M7 9 H14 M7 13 H12','Files':'M0 4 H7 L10 7 H19 V16 H0 Z M0 4 V2 H7 L10 4 H17 V7','Actions':'M4 5 H15 M9 0 V5 M5 7 Q9 6 13 7 L15 14 H3 Z M7 16 Q9 19 11 16','Settings':'M8 0 H12 L13 3 L16 3 L19 7 L17 10 L19 13 L16 17 L13 16 L12 19 H8 L7 16 L4 17 L1 13 L3 10 L1 7 L4 3 L7 3 Z M10 6 A4 4 0 1 0 10 14 A4 4 0 1 0 10 6'}
 s.append(f'<g transform="translate({x} {y})">');path(d[k],c,1.5);s.append('</g>')
def btn(x,y,w,t,primary=False):
 r(x,y,w,34,teal if primary else inset,5,None if primary else edge);txt(x+w/2,y+22,t,13,'#122824' if primary else white,600,'middle')
def lbl(x,y,t,c=grey):txt(x,y,t,12,c,600)
def status(x,y,t,c=teal):circ(x,y-4,4,c);txt(x+12,y,t,13,c,600)
def box(x,y,w,h):r(x,y,w,h,pane,8,edge)
def title(x,y,t,sub=None):txt(x,y,t,19,white,600);sub and txt(x,y+23,sub,13,grey)
def bar(x,y,w,v,c=teal):r(x,y,w,6,edge,3);r(x,y,max(2,w*v),6,c,3)
def spark(x,y,w,h,vs,c=teal):
 p=[(x+i*w/(len(vs)-1),y+h-h*v) for i,v in enumerate(vs)]
 path('M'+' L'.join(f'{a:.1f} {b:.1f}'for a,b in p),c,2)
def base(k,head,sub):
 global s;s=[f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}" font-family="Segoe UI Variable, Inter, sans-serif">']
 r(0,0,W,H,bg,0);r(0,0,W,44,nav,0);line(0,44,W,44);circ(27,22,10,inset);path('M19 22 H35 M27 14 V30',teal,1.2);circ(27,22,3,teal);txt(47,27,'Observatory',14,white,600)
 txt(1230,27,'Illustrative demo',12,amber,600);txt(1352,27,'—',15,grey);txt(1385,27,'□',15,grey);txt(1418,27,'×',17,grey)
 r(0,45,222,855,nav,0);line(222,45,222,900);lbl(22,78,'OVERVIEW')
 for j,k2 in enumerate(['Today','Devices','Activity & resources','Places','Spending','Media','Journal','Files','Actions','Settings']):
  y=92+j*46+(22 if j>=2 else 0)
  if j==2:lbl(22,y-9,'LIFE & SYSTEM')
  if k2==k:r(10,y,201,40,inset,5);r(10,y+8,3,24,teal,1)
  icon(23,y+10,k2,teal if k==k2 else grey);txt(54,y+25,k2,14,white if k==k2 else grey,600 if k==k2 else 400)
 line(18,676,204,676);lbl(22,703,'YOUR DEVICES');status(25,734,'This PC');txt(37,755,'Local capture on',12,grey)
 status(25,788,'Android phone',amber);txt(37,809,'Last sync 18 min ago',12,grey);txt(22,875,'Local-first  ·  2 devices',12,grey)
 txt(250,85,head,28,white,600);txt(250,109,sub,14,grey)
 btn(1224,62,92,'All devices');btn(1324,62,92,'Search  Ctrl K');line(240,126,1416,126)
def done(name):s.append('</svg>');(O/(name+'.svg')).write_text(''.join(s))
def tabs(items,active):
 x=250
 for t,w in items:btn(x,142,w,t,t==active);x+=w+8
# today: narrative day selection
base('Today','Today','Thursday, 17 September  ·  Local time')
tabs([('‹',36),('17 Sep 2026',130),('›',36),('Today',70)],'Today');btn(1129,142,124,'Compare day');btn(1261,142,155,'Show evidence')
box(250,190,841,137);title(270,218,'Day summary','Observed activity, not productivity scores')
for x,vl,desc,c in [(270,'6h 18m','Unique device use',white),(535,'1h 24m','Overlap',white),(790,'35 min','Unobserved',amber)]:txt(x,272,vl,28,c,600);txt(x,298,desc,13,grey)
box(250,339,841,535);title(270,368,'Timeline','Two device lanes, one clock')
for i,t in enumerate(['08','10','12','14','16','18','20']):
 x=365+i*112;txt(x,418,t+':00',12,grey,400,'middle');line(x,427,x,529)
lbl(270,456,'PC');lbl(270,494,'PHONE')
for y,seg in [(440,[(40,110,blue),(170,112,teal),(310,87,lilac),(425,120,blue),(625,37,amber)]),(477,[(45,75,teal),(160,92,lilac),(290,92,amber),(405,65,teal),(560,95,lilac)])]:
 r(365,y,672,20,inset,3)
 for a,b,c in seg:r(365+a,y,b,20,c,3)
line(864,427,864,529,white,1.5);txt(864,549,'16:53',13,white,600,'middle')
line(270,566,1071,566)
for i,(tm,head,detail,c) in enumerate([('08:52','Development session','PC · Editor + browser · 1h 48m',blue),('11:14','Travel interval','Phone · observed route · GPS gap',teal),('14:10','Class notes','Journal · 36m recording · transcript pending',lilac),('16:53','Resource spike','PC · compiler · GPU unavailable',amber)]):
 y=596+i*65;txt(270,y,tm,13,grey);circ(343,y-4,5,c);txt(363,y,head,15,white,600);txt(363,y+22,detail,13,grey);txt(1056,y+5,'›',18,grey,400,'end');line(363,y+40,1070,y+40)
box(1105,190,311,684);title(1125,218,'Intelligence','Evidence, not guesses')
status(1125,269,'Supported signal');copy(1125,309,['A long work block','had a short CPU spike.'],17,white,24,600)
copy(1125,368,['16:53–17:01 · This PC','Compiler: 82% sample peak','3 samples missing in gap'],13,grey,22)
btn(1125,447,271,'Inspect process history');line(1125,498,1396,498)
status(1125,526,'Needs review',amber);copy(1125,564,['A journal session','is ready to transcribe.'],16,white,23,600);copy(1125,618,['36 minutes · local recording','Transcript not generated'],13,grey,22);btn(1125,679,271,'Review journal')
line(1125,734,1396,734);copy(1125,762,['Coverage matters','Phone is 18 minutes behind.','No activity inferred for gaps.'],13,grey,22)
done('01-today')
# resource history
base('Activity & resources','Activity & resources','This PC  ·  Historical sample range')
tabs([('Overview',102),('Processes',104),('Windows & apps',138),('Websites',100)],'Processes');btn(1080,142,164,'17 Sep · 14:00–18:00');btn(1252,142,164,'Export visible rows')
box(250,190,1166,265);title(270,220,'Resource history','4 hours · selected interval highlighted')
for i,(n,v,c) in enumerate([('CPU','38%',blue),('Memory','7.4 GB',lilac),('GPU','12%',teal),('Disk','3.8 MB/s',amber),('Network','1.1 Mb/s',blue)]):
 x=270+i*229;txt(x,264,n,13,grey);txt(x,289,v,23,white,600);spark(x,303,180,30,[.15,.32,.2,.42,.23,.54,.4,.65,.35,.18,.28,.41,.22],c)
for j in range(4):line(270,347+j*25,1396,347+j*25,edge,.8)
r(1076,345,54,80,'#2d3c4d',2)
spark(270,348,1126,76,[.15,.2,.16,.22,.28,.25,.19,.34,.31,.18,.4,.45,.14,.17,.18,.22,.23,.24,.29,.23,.57,.82,.7,.39,.31,.25,.21,.25,.19,.25,.23],blue)
line(1082,345,1082,426,blue,1.5)
for i,t in enumerate(['14:00','15:00','16:00','17:00','18:00']):txt(270+i*281.5,443,t,12,grey,400,'middle')
box(250,467,867,407);title(270,497,'Processes');txt(1096,497,'11 sampled',13,grey,400,'end')
cols=[(270,'Process'),(487,'CPU avg'),(590,'Memory peak'),(718,'GPU avg'),(810,'Disk I/O'),(931,'Network')]
for x,t in cols:lbl(x,535,t)
rows=[('Compiler','36.4%','1.8 GB','—','412 MB','0 MB'),('Browser','19.8%','2.4 GB','7.2%','86 MB','194 MB'),('Editor','8.1%','694 MB','1.3%','42 MB','7 MB'),('Desktop manager','4.2%','281 MB','3.1%','3 MB','0 MB'),('System','2.9%','1.1 GB','—','73 MB','1 MB'),('Media player','1.2%','213 MB','9.4%','12 MB','42 MB')]
for i,row in enumerate(rows):
 y=552+i*47
 if i==0:r(261,y,844,43,inset,4);r(261,y+8,3,27,teal,1)
 for j,(x,t) in enumerate(cols):txt(x,y+26,row[j],14,white if j==0 else grey,600 if j==0 else 400)
 line(270,y+44,1095,y+44)
txt(270,856,'— means unavailable, not zero · select a row to inspect',12,grey)
box(1129,467,287,407);title(1149,497,'Compiler');txt(1149,521,'Selected process · 16:52–17:02',13,grey);txt(1149,562,'82%',29,white,600);txt(1149,583,'Sampled CPU peak',13,grey)
spark(1149,604,248,54,[.1,.17,.25,.71,.82,.62,.4,.22,.17],blue);line(1149,675,1396,675);copy(1149,703,['PID 4812 · start 16:52','Disk read 412 MB','GPU data unavailable','3 sampling gaps'],13,grey,24);btn(1149,813,247,'View related timeline')
done('02-activity-resources')
# devices
base('Devices','Devices','Independent sources, one timeline')
btn(1260,142,156,'Pair another device',True)
for x,name,platform,state,last,used,c in [(250,'This PC','Windows ARM64','Connected','Just now','5h 41m',teal),(840,'Android phone','Android 11','Sync delayed','18 min ago','2h 01m',amber)]:
 box(x,190,576,201);icon(x+22,219,'Devices',c);txt(x+60,234,name,20,white,600);txt(x+60,257,platform,13,grey);status(x+22,289,state,c);txt(x+22,333,used,26,white,600);txt(x+22,355,'Observed device use',13,grey);txt(x+275,332,last,20,white,600);txt(x+275,355,'Last successful observation',13,grey)
box(250,404,1166,300);title(270,433,'Capture coverage','A connected device does not imply every source is enabled')
lbl(750,470,'THIS PC');lbl(1060,470,'ANDROID')
for i,(n,a,b) in enumerate([('App & window activity','On · local','On · synced'),('CPU / RAM / GPU','On · sampled','Not supported'),('Location & routes','Not enabled','On · 18 min old'),('Media and files','Explicit access only','Selected folders only'),('Audio journal','Not recording','Not recording')]):
 y=503+i*39;txt(270,y,n,14,white,600);txt(750,y,a,14,teal if a.startswith('On') else grey);txt(1060,y,b,14,amber if 'old' in b else grey);line(270,y+13,1396,y+13)
box(250,716,1166,158);title(270,746,'Shared securely','Peer identity verified · independent file, summary and journal grants');btn(270,788,148,'Manage pairing');btn(426,788,146,'Inspect outbox');btn(580,788,164,'Review data scopes');txt(270,855,'Pausing capture retains records. Revoking a grant blocks future access.',13,grey)
done('03-devices')
# places
base('Places','Places','17 September · Observed routes and visits')
tabs([('Day',100),('17 September',126)],'Day');btn(1200,142,216,'Map settings')
box(250,190,820,684);title(270,220,'Observed route','Illustrative map geography, not actual personal location')
r(270,259,780,594,'#293334',5)
for x,y,w,h in [(312,291,180,90),(785,610,226,198),(581,267,150,130),(280,590,130,210)]:r(x,y,w,h,'#334439',5)
for i in range(10):
 x=310+i*78;path(f'M{x} 259 Q{x+35} 460 {x-28} 620 T{x+18} 853','#4b585b',2)
for i in range(9):
 y=285+i*65;path(f'M270 {y} Q490 {y-32} 705 {y+26} T1050 {y-15}','#46565a',2)
path('M320 260 Q460 460 400 550 Q360 630 520 690 Q650 790 760 850','#536a70',10)
path('M383 445 L435 460 L500 484 L575 481 L621 542 L650 596 L707 624',teal,5)
line(707,624,809,682,amber,4,'7 8');path('M809 682 L883 703 L918 760',teal,5)
for x,y,t in [(383,445,'08:12 start'),(575,481,'11:14 stop'),(918,760,'17:42 end')]:
 circ(x,y,7,teal);r(x-5,y-34,115,25,bg,4);txt(x+4,y-17,t,12,white)
r(743,634,115,25,bg,4);txt(751,651,'Coverage gap',12,amber);btn(990,280,40,'+');btn(990,321,40,'−');txt(287,833,'Schematic demo · production renders local OSM packs',12,grey)
box(1084,190,332,684);title(1104,220,'Visits & movement');txt(1104,266,'2.1 km',28,white,600);txt(1104,288,'Observed route length',13,grey);line(1104,312,1396,312)
for i,(a,b,c) in enumerate([('08:12','Place A','52 min · user label'),('11:14','Place B','2h 06m · approximate'),('15:40','Unknown interval','Location samples missing'),('17:42','Place C','Last observed')]):
 y=344+i*94;circ(1111,y-4,4,amber if i==2 else teal);txt(1127,y,a,13,grey);txt(1127,y+25,b,17,white,600);txt(1127,y+46,c,13,grey)
btn(1104,747,292,'Inspect route samples');btn(1104,789,292,'Export selected interval');txt(1104,849,'Missing coordinates are not interpolated.',12,grey)
done('04-places')
# spending
base('Spending','Spending','September · Notification and imported records')
tabs([('September',125)],'September');btn(1024,142,170,'Import statement');btn(1202,142,214,'Manage sources')
box(250,190,1166,150);title(270,220,'Observed outflow','Observed transactions; not a bank balance')
for x,v,t,c in [(270,'₹8,460','Total outflow',white),(625,'₹2,140','Food & essentials',white),(940,'3 entries','Need category review',amber)]:txt(x,278,v,30,c,600);txt(x,306,t,13,grey)
box(250,353,424,521);title(270,384,'By category')
for i,(n,v,p,c) in enumerate([('Food & essentials','₹2,140',.83,teal),('Transport','₹1,860',.72,blue),('Education','₹1,550',.6,lilac),('Subscriptions','₹990',.38,amber),('Other','₹1,920',.74,grey)]):
 y=430+i*74;txt(270,y,n,14,white,600);txt(650,y,v,14,white,600,'end');bar(270,y+16,380,p,c)
txt(270,851,'No account numbers or bank credentials.',12,grey)
box(687,353,729,521);title(707,384,'Transactions');txt(1396,384,'Imported sample',13,amber,600,'end')
for x,t in [(707,'DATE'),(809,'DESCRIPTION'),(1128,'CATEGORY')]:lbl(x,422,t)
txt(1396,422,'AMOUNT',12,grey,600,'end')
for i,(dt,n,cat,v) in enumerate([('17 Sep','Campus canteen','Food','₹160'),('16 Sep','Transit pass','Transport','₹380'),('14 Sep','Online course','Education','₹750'),('13 Sep','Unknown merchant','Review','₹299'),('10 Sep','Subscription','Subscriptions','₹490'),('09 Sep','Groceries','Essentials','₹1,380')]):
 y=457+i*57;txt(707,y,dt,14,grey);txt(809,y,n,14,white,600);txt(1128,y,cat,13,amber if cat=='Review' else grey);txt(1396,y,v,14,white,600,'end');line(707,y+18,1396,y+18)
btn(707,822,172,'Review uncategorized');txt(1396,845,'3 need attention',12,amber,400,'end')
done('05-spending')
# media
base('Media','Media','Observed playback and reading · 17 September')
tabs([('Today',95),('All devices',115)],'Today');btn(1261,142,155,'Export summary')
box(250,190,1166,150);title(270,220,'Consumption')
for x,v,t in [(270,'2h 56m','Observed playback'),(600,'47m','Foreground video'),(930,'1h 12m','Background audio')]:txt(x,274,v,29,white,600);txt(x,300,t,13,grey)
box(250,353,760,521);title(270,383,'Playback history')
for i,(t,n,de,c) in enumerate([('08:03','Music session','Phone · background audio · 32m',lilac),('12:21','Video playback','PC · foreground · 29m',blue),('14:05','Podcast','Phone · title unavailable · 40m',teal),('17:18','Video playback','Phone · foreground · 18m',blue),('19:07','Media player','PC · playback duration incomplete',amber)]):
 y=425+i*78;r(270,y-15,43,43,inset,5);icon(282,y-4,'Media',c);txt(329,y,t,12,grey);txt(329,y+22,n,16,white,600);txt(329,y+43,de,13,grey);line(270,y+56,990,y+56)
box(1022,353,394,521);title(1042,384,'By playback context')
for i,(n,v,p,c) in enumerate([('Music','72 min',.74,lilac),('Video','47 min',.49,blue),('Podcast','40 min',.41,teal),('Unknown','17 min',.18,amber)]):
 y=436+i*80;txt(1042,y,n,14,white,600);txt(1396,y,v,14,white,600,'end');bar(1042,y+19,354,p,c)
copy(1042,814,['Playback state does not establish','listening or attention.'],13,grey)
done('06-media')
# journal
base('Journal','Journal','Notes, recordings and transcripts · explicitly started sessions')
tabs([('17 September',136)],'17 September');btn(1121,142,140,'Import recording');btn(1269,142,147,'Start recording',True)
box(250,190,320,684);title(270,220,'Sessions')
for i,(t,n,d,c) in enumerate([('14:10–14:46','Class notes','36m · transcript pending',lilac),('09:20–09:32','Personal note','12m · transcript ready',teal),('Yesterday','Evening reflection','9m · stored locally',grey)]):
 y=265+i*94
 if i==0:r(260,y-19,300,82,inset,5);r(260,y-10,3,65,teal,1)
 txt(274,y,t,12,grey);txt(274,y+23,n,16,white,600);txt(274,y+45,d,13,c)
txt(270,850,'Microphone off while stopped.',12,grey)
box(582,190,834,684);title(604,220,'Class notes','14:10–14:46 · Android phone · session granted')
status(604,277,'Stored locally');txt(604,334,'36:02',33,white,600);txt(604,358,'Recording duration',13,grey);r(604,379,790,95,inset,5)
random.seed(3)
for i in range(154):
 a=10+random.random()*35;x=612+i*5;line(x,427-a/2,x,427+a/2,lilac,2)
line(650,386,650,468,white,1.5);txt(604,496,'02:09',12,grey);txt(1394,496,'36:02',12,grey,400,'end')
btn(604,514,88,'▶ Play');btn(700,514,113,'1× speed');btn(821,514,140,'Save a note')
line(604,569,1394,569);title(604,601,'Transcript');copy(604,642,['Not generated. Choose a local engine or authorize your own remote','service explicitly. Review retention before sending.'],14,grey,23)
btn(604,696,158,'Transcribe locally',True);btn(771,696,174,'Choose service');line(604,755,1394,755);copy(604,786,['Session controls','Audio, transcript and notes retain separately.'],14,grey,23);btn(1208,808,186,'Manage retention')
done('07-journal')
# files
base('Files','Files','Android phone · approved folder scope: Camera')
tabs([('‹ Phone',120),('Pictures / Camera',190)],'Pictures / Camera');btn(1119,142,137,'Renew scope');btn(1264,142,152,'Transfers')
box(250,190,838,684);title(270,220,'Camera','Cached thumbnails · scope expires in 22 minutes')
btn(270,261,90,'Grid',True);btn(369,261,90,'List');btn(913,261,155,'Sort: newest')
colors=[('#3d5968','#87a8be'),('#65584b','#d7b997'),('#354f43','#86b58f'),('#514d67','#b6a2db'),('#5c655c','#93aa92'),('#53606a','#b3c5cd')]
for i,(a,b) in enumerate(colors):
 x=270+(i%3)*265;y=310+(i//3)*229;r(x,y,250,178,a,5)
 path(f'M{x+4} {y+155} L{x+73} {y+72} L{x+123} {y+128} L{x+178} {y+49} L{x+246} {y+155} Z',b,1,b);circ(x+188,y+31,14,amber);r(x+10,y+10,24,24,bg,4,edge)
 if i==0:r(x+10,y+10,24,24,teal,4);txt(x+22,y+27,'✓',15,bg,600,'middle');r(x-2,y-2,254,182,'none',6,teal)
 txt(x,y+198,f'DEMO_{i+1:03d}.jpg',14,white,600);txt(x,y+217,'Illustrative thumbnail',12,grey)
txt(270,854,'6 sample items · production requests additional pages only as needed.',12,grey)
box(1100,190,316,684);title(1120,220,'Selected file');txt(1120,259,'DEMO_001.jpg',17,white,600);txt(1120,284,'3.2 MB · image/jpeg',13,grey)
r(1120,308,276,105,'#3d5968',5);path('M1125 405 L1195 343 L1245 391 L1300 328 L1391 404 Z','#87a8be',1,'#87a8be');line(1120,438,1396,438)
copy(1120,469,['Grant: Camera folder only','Read access: temporary','No gallery-wide permission'],14,grey,26)
btn(1120,563,276,'Save selected file',True);btn(1120,609,276,'Share to paired device');line(1120,664,1396,664)
title(1120,694,'Transfer status');copy(1120,729,['No transfer running.','Choose destination before download.','Verify size and checksum on finish.'],13,grey,22);btn(1120,820,276,'View transfer history')
done('08-files')
# settings
base('Settings','Settings','Control collection, permissions, sharing and retention')
box(250,190,1166,684);title(270,220,'Privacy and data controls')
for i,(n,d,v,c) in enumerate([('Local capture','Pause every collector on this PC without deleting records.','Running',teal),('App & window titles','Track app usage; titles optional and local by default.','Selective',teal),('Website domains','Store domains, not full URLs or page contents by default.','Enabled',teal),('Audio journal','Explicit start/stop. Automatic transfer only by session grant.','Stopped',grey),('Paired device scope','Review or revoke each device’s grants separately.','2 devices',teal),('Financial imports','Manual statement import. No bank credentials.','Not connected',grey),('Retention','Separate retention for events, routes, media and recordings.','Configure',amber),('Local storage and export','Encrypt records. Export only chosen date range and scope.','Manage',grey)]):
 y=257+i*74;txt(270,y,n,16,white,600);txt(270,y+24,d,14,grey);txt(1158,y+8,v,14,c,600,'end');btn(1220,y-15,176,'Pause capture' if i==0 else 'Review');line(270,y+42,1396,y+42)
done('09-settings')

# device actions
base('Actions','Actions','Authorized device commands · separate from reminders')
tabs([('Action log',104),('Pending',96),('Scheduled',108)],'Action log');btn(1255,142,161,'Create action',True)
box(250,190,746,684);title(270,220,'Recent device actions','Only owner-approved signed commands')
for i,(n,t,st,c,desc) in enumerate([('Set an alarm','Tomorrow · 06:30','Not sent',amber,'Android phone · review before dispatch'),('Share summary','17 Sep · 18:02','Verified receipt',teal,'Android phone → This PC'),('Download selected file','17 Sep · 16:20','Confirmed',teal,'Approved camera scope'),('Pause capture','17 Sep · 12:05','Confirmed',teal,'This PC · capture paused'),('Open Clock alarm','16 Sep · 21:00','Clock opened',blue,'Alarm creation not independently confirmed')]):
 y=263+i*113
 if i==0:r(260,y-19,726,100,inset,5);r(260,y-10,3,80,teal,1)
 txt(276,y,n,16,white,600);txt(276,y+25,t,13,grey);txt(276,y+49,desc,13,grey);status(772,y+3,st,c);line(276,y+71,976,y+71)
txt(270,852,'Command sent is not the same as OS completion.',12,grey)
box(1008,190,408,684);title(1028,220,'Review alarm','New device action')
lbl(1028,261,'TARGET DEVICE');r(1028,272,368,38,inset,5,edge);txt(1041,296,'Android phone',15,white,600);status(1028,336,'Paired identity verified')
lbl(1028,379,'TIME');r(1028,390,368,47,inset,5,edge);txt(1041,421,'06:30',24,white,600);txt(1382,420,'Tomorrow',14,grey,400,'end')
lbl(1028,474,'LABEL');r(1028,485,368,38,inset,5,edge);txt(1041,510,'Morning alarm',14,white)
line(1028,553,1396,553);copy(1028,582,['Uses Android Clock via its system alarm action.','You are approving one time and one target.','If Clock requires confirmation, finish on phone.'],13,grey,22)
status(1028,670,'Awaiting your approval',amber)
btn(1028,694,368,'Approve and send to Clock',True);btn(1028,738,368,'Cancel')
copy(1028,808,['Offline requests expire instead of setting a late','alarm. A scheduled state requires confirmation.'],12,grey,20)
done('10-device-actions')
# Compact actual logical size; not a scaled screenshot
W,H=1024,768
s=[f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}" font-family="Segoe UI Variable, Inter, sans-serif">']
r(0,0,W,H,bg,0);r(0,0,W,44,nav,0);line(0,44,W,44);circ(27,22,10,inset);path('M19 22 H35 M27 14 V30',teal,1.2);circ(27,22,3,teal);txt(47,27,'Observatory',14,white,600);txt(815,27,'Illustrative demo',12,amber,600);txt(946,27,'—',15,grey);txt(974,27,'□',15,grey);txt(1003,27,'×',17,grey)
r(0,45,56,723,nav,0);line(56,45,56,768)
for j,k in enumerate(['Today','Devices','Activity & resources','Places','Spending','Media','Journal','Files','Actions','Settings']):
 y=72+j*48
 if j==2:r(5,y,46,40,inset,6);r(5,y+8,3,24,teal,1)
 icon(18,y+10,k,teal if j==2 else grey)
txt(78,82,'Activity & resources',26,white,600);txt(78,107,'This PC · historical sample range',13,grey);btn(891,62,112,'Search Ctrl K')
tabs_compact=[('Overview',95),('Processes',100),('Windows & apps',137),('Websites',93)]
x=78
for t,w in tabs_compact:btn(x,132,w,t,t=='Processes');x+=w+8
btn(825,132,178,'17 Sep · 14:00–18:00')
box(78,181,925,211);title(98,209,'CPU history','Graph range 4h · select a time interval')
for j in range(3):line(98,252+j*46,983,252+j*46)
r(722,251,43,93,'#2d3c4d',2);spark(98,252,885,92,[.15,.2,.16,.22,.28,.25,.19,.34,.31,.18,.4,.45,.14,.17,.18,.22,.23,.24,.29,.23,.57,.82,.7,.39,.31,.25,.21,.25,.19,.25,.23],blue)
line(736,251,736,345,blue,1.5)
for i,t in enumerate(['14:00','15:00','16:00','17:00','18:00']):txt(98+i*221,368,t,12,grey,400,'middle')
box(78,404,925,344);title(98,433,'Processes');txt(981,433,'Select row to open details →',13,grey,400,'end')
cols2=[(98,'Process'),(356,'CPU avg'),(490,'Memory peak'),(634,'GPU avg'),(752,'Disk I/O'),(891,'Network')]
for xx,t in cols2:lbl(xx,471,t)
for i,row in enumerate([('Compiler','36.4%','1.8 GB','—','412 MB','0 MB'),('Browser','19.8%','2.4 GB','7.2%','86 MB','194 MB'),('Editor','8.1%','694 MB','1.3%','42 MB','7 MB'),('Desktop manager','4.2%','281 MB','3.1%','3 MB','0 MB'),('System','2.9%','1.1 GB','—','73 MB','1 MB')]):
 y=486+i*46
 if i==0:r(88,y,905,42,inset,4);r(88,y+8,3,26,teal,1)
 for j,(xx,t) in enumerate(cols2):txt(xx,y+26,row[j],14,white if j==0 else grey,600 if j==0 else 400)
 line(98,y+43,983,y+43)
txt(98,737,'Selected details open in place; Back restores this exact selection.',12,grey)
done('11-compact-1024')
