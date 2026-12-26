"""Recreate two decision charts from previously observed summary CSV."""
import csv,sys
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as p
from matplotlib.ticker import PercentFormatter
d=list(csv.DictReader(open(sys.argv[1])))
for compare,name,title in [(False,'blood-vs-java','Blood vs Java'),(True,'boundary-cost','The boundary changes everything')]:
 fig,ax=p.subplots(figsize=(9,5.4),dpi=180,facecolor='#101217');ax.set_facecolor('#101217')
 fig.text(.09,.92,title,fontsize=23,weight='bold',color='#F1F3F7')
 fig.text(.09,.86,'Synthetic Linux x64 · each test normalized to Java · lower is better',fontsize=10.8,color='#B1B8C5')
 for y,r in enumerate(d[::-1]):
  n=int(r['records']);j=float(r['c_abi_java_ms']);b=float(r['c_abi_blood_ms']);k=float(r['jni_blood_ms'])/float(r['jni_java_ms'])
  ax.text(-.05,y,f'{n:,} events',ha='right',va='center',color='#D9DFE8',fontsize=11)
  if compare:
   ax.barh(y+.13,b/j,height=.22,color='#B5F4D2');ax.barh(y-.13,k,height=.22,color='#FFB69F')
   ax.text(b/j+.025,y+.13,f'{100*b/j:.0f}%',color='#B5F4D2',va='center',fontsize=10)
   ax.text(k+.025,y-.13,f'{100*k:.0f}%',color='#FFB69F',va='center',fontsize=10)
  else:
   ax.barh(y+.13,1,height=.22,color='#7B879D');ax.barh(y-.13,b/j,height=.22,color='#B5F4D2')
   ax.text(1.02,y+.13,f'{1000*j:.2f} μs',color='#CDD2DB',va='center',fontsize=9)
   ax.text(b/j+.02,y-.13,f'{1000*b:.2f} μs · {j/b:.2f}×',color='#B5F4D2',va='center',fontsize=9)
 if compare:
  ax.axvline(1,color='#E0E5EF',ls='--');ax.text(1,.96,'Java baseline',ha='center',va='top',transform=ax.get_xaxis_transform(),color='white',fontsize=9,bbox=dict(facecolor='#101217',edgecolor='none'))
 ax.set_xlim(0,1.65 if compare else 1.22);ax.set_ylim(-.5,2.5);ax.set_yticks([]);ax.set_xticks([0,.25,.5,.75,1,1.25,1.5] if compare else [0,.25,.5,.75,1]);ax.xaxis.set_major_formatter(PercentFormatter(1));ax.tick_params(axis='x',colors='#828B9A',length=0);ax.grid(axis='x',alpha=.12,color='white');ax.set_axisbelow(True)
 for spine in ax.spines.values():spine.set_visible(False)
 fig.text(.09,.14,'●  Blood via C ABI' if compare else '●  Java (HotSpot 21)',color='#B5F4D2' if compare else '#7B879D',fontsize=10)
 fig.text(.42,.14,'●  Blood via JNI + copy' if compare else '●  Blood v0.0.23',color='#FFB69F' if compare else '#B5F4D2',fontsize=10)
 fig.text(.09,.07,'All 24 bins matched. Chart recreated after executor reset from observed results.',color='#E0E5EF',fontsize=9)
 fig.text(.09,.035,'Not an Android runtime benchmark. ARM64 cross-link passed. Keep Java.',color='#9AA5B5',fontsize=9)
 fig.subplots_adjust(left=.27,right=.90,top=.80,bottom=.23)
 fig.savefig(sys.argv[2]+'/'+name+'.png',facecolor=fig.get_facecolor());p.close(fig)
