import sherpa_onnx as so, numpy as np, json, os, pickle, random
from scipy.signal import resample_poly
random.seed(1); np.random.seed(1)
def tts(d):
    f=[x for x in os.listdir(f'tts/{d}') if x.endswith('.onnx')][0]
    return so.OfflineTts(so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(vits=so.OfflineTtsVitsModelConfig(model=f'tts/{d}/{f}',tokens=f'tts/{d}/tokens.txt',data_dir=f'tts/{d}/espeak-ng-data'),num_threads=2)))
def say(t,text,sid,sp):
    a=t.generate(text,sid=sid,speed=sp)
    if not a.sample_rate: a=t.generate(text.replace("!","."),sid=sid,speed=1.0)
    x=np.array(a.samples,np.float32); return resample_poly(x,16000,t.sample_rate).astype(np.float32)
V=tts('vits-piper-en_GB-vctk-medium'); L=tts('vits-piper-en_US-libritts_r-medium')
m=json.load(open('tts/vits-piper-en_GB-vctk-medium/en_GB-vctk-medium.onnx.json'))['speaker_id_map']; inv={v:k for k,v in m.items()}
print(V.num_speakers,L.num_speakers,m.get('p326'),m.get('p374'))
pos=[];neg=[]
for s in range(V.num_speakers):
    for sp in (.9,1.15): pos.append((inv.get(s,str(s)),say(V,'Hey Ghost!',s,sp)))
for s in range(0,900,9): pos.append((f'l{s}',say(L,'Hey, Ghost.',s,random.choice([.9,1.,1.2]))))
conf=["Hey Gus, are you going to the coast this weekend?","We should go straight home after school.","The most important thing is to go slow.","Hey, go stand over there.","He goes to the shops most days.","Hey guess what happened today.","I had toast and a roast for lunch.","Okay, go start the car please.","Hey, coast is clear, come on.","They got the ghost costume for the party.","Hey, go straight to bed.","The host said hey, close the door."]
norm=["The weather tomorrow should be fine with a top of twenty seven degrees and light winds in the afternoon.","Can you grab some milk and bread on the way home, and maybe something for dinner as well.","Police are asking for anyone with information to come forward after an incident on the highway last night.","And that is a fantastic shot, he has gone the length of the field and put it through the middle.","I told her we would be there by six but the traffic was terrible, so we ended up being late.","Welcome back to the show, tonight we are cooking a slow roast lamb with garlic and rosemary."]
for i in range(260):
    t=V if i%2 else L; neg.append(('c',say(t,random.choice(conf),random.randrange(t.num_speakers),random.uniform(.9,1.2))))
for i in range(240):
    t=V if i%2 else L; neg.append(('n',say(t,random.choice(norm),random.randrange(t.num_speakers),random.uniform(.9,1.2))))
pickle.dump((pos,neg),open('clips.pkl','wb')); print(len(pos),len(neg),sum(len(x) for _,x in neg)/16000/60)
