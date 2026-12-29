import json,subprocess,pathlib,tempfile
exe=pathlib.Path('build/worker-protocol-cli').resolve()
def run(doc):
    if isinstance(doc,dict):doc=json.dumps(doc,ensure_ascii=False)
    out=subprocess.run([str(exe)],input=doc.encode(),capture_output=True,timeout=3)
    assert out.returncode==0 and len(out.stdout)<1024
    return json.loads(out.stdout)
assert run({'v':1,'op':'status'})=={'ok':True,'scope':'synthetic_protocol_only','op':'status'}
assert run({'v':1,'op':'list','after':'c94fba49-4a54-4558-8e8c-04bc2efa6a60'})['ok']
assert run({'v':1,'op':'enroll_cancel'})['ok']
for doc in [{'v':1,'op':'status','endpoint':'http://127.0.0.1'},{"v":1,"op":"receive","id":"c94fba49-4a54-4558-8e8c-04bc2efa6a60","destination":"C:\\x\\..\\secret"},'{"v":1,"op":"status"}{"v":1,"op":"status"}','{"v":1,"op":"status","op":"send"}','x'*131073]:
    assert not run(doc)['ok']
print('PASS process-level stdin EOF, bounded single JSON, pagination and pending-cancel schemas, hostile requests fail; no file/network actions in host fixture')
id='c94fba49-4a54-4558-8e8c-04bc2efa6a60'
valid={'v':1,'op':'media_download_begin','item_id':id,'revision':'0'*64,'destination':r'C:\Users\Owner\Downloads'}
assert run(valid)['ok']
for op in ('media_download_status','media_download_next','media_download_pause','media_download_finalize','media_download_discard'):
    assert run({'v':1,'op':op})['ok']
    assert not run({'v':1,'op':op,'destination':r'C:\Downloads'})['ok']
for change in ({'destination':r'\\server\share'},{'destination':r'C:\Users\..\system'},{'destination':r'C:\Users\NUL'},{'destination':r'C:\Users\x:stream'},{'item_id':'../oops'},{'revision':'x'*64},{'source':r'C:\x'}):
    assert not run(dict(valid,**change))['ok']
print('PASS download IPC: explicit folder and exact opaque ID/revision, six verbs, no arbitrary source/override/path traversal')
nav={'v':1,'op':'media_request','operation':'list','args':{'cursor':None,'limit':50,'folder_id':None}}
assert run(nav)['ok']
assert run(dict(nav,args=dict(nav['args'],folder_id=id)))['ok']
assert run(dict(nav,args=dict(nav['args'],cursor='0'*64+':1:'+'a'*64)))['ok']
for args in (dict(nav['args'],folder_id='../outside'),dict(nav['args'],folder_id='C:/data'),dict(nav['args'],cursor='../../'),dict(nav['args'],limit=51),dict(nav['args'],path='secret'),dict(nav['args'],cursor='0'*64+':12345:'+'a'*64)):
    assert not run(dict(nav,args=args))['ok']
thumb={'v':1,'op':'media_request','operation':'thumbnail','args':{'item_id':id,'revision':'0'*64}}
assert run(thumb)['ok']
assert not run(dict(thumb,args=dict(thumb['args'],folder_id=id)))['ok']
print('PASS folder request IPC: immutable opaque UUID/null, exact cursor/limit, no paths or unknown args')
assert run({'v':1,'op':'stats_import','source':r'C:\Downloads\signed.json'})['ok']
assert run({'v':1,'op':'stats_list','day':'2026-12-28'})['ok']
assert run({'v':1,'op':'stats_read','device_id':id,'source_id':id,'day':'2026-12-28'})['ok']
assert run({'v':1,'op':'stats_inbox'})['ok']
assert run({'v':1,'op':'stats_receive','id':id})['ok']
for d in [{'v':1,'op':'stats_import','source':r'C:\Users\..\secret'}, {'v':1,'op':'stats_list','day':'2026-02-30'}, {'v':1,'op':'stats_list','day':'../../secret'}, {'v':1,'op':'stats_read','device_id':'../','source_id':id,'day':'2026-12-28'},{'v':1,'op':'stats_receive','id':id,'destination':r'C:\x'},{'v':1,'op':'send','recipient':id,'source':r'C:\x.json','kind':'stats','mime':'application/json'},{'v':1,'op':'send','recipient':id,'source':r'C:\x.json','kind':'file','mime':'application/vnd.observatory.stats-v1+json'}]:
    assert not run(d)['ok']
print('PASS stats IPC: explicit signed import, exact civil day/device/source, dedicated receive only, reserved kind/MIME deny generic send')
send_stats={'v':1,'op':'stats_send_day','recipient':id,'source':r'C:\Users\Owner\Collector','day':'2026-12-28','share_apps':False}
assert run(send_stats)['ok']
assert run({'v':1,'op':'stats_send_list'})['ok']
assert run({'v':1,'op':'stats_send_resume','id':id})['ok']
for change in ({'source':r'\\server\share'},{'source':r'C:\Users\..\secret'},{'source':r'C:\data:stream'},{'day':'2026-02-30'},{'recipient':'../'},{'share_apps':1},{'doc':{}},{'source_id':id}):
    assert not run(dict(send_stats,**change))['ok']
assert not run({'v':1,'op':'stats_send_resume','id':id,'recipient':id})['ok']
print('PASS reciprocal stats IPC: exact explicit recipient/source/day/boolean, same-ID retry, no arbitrary signed document/source ID')
session='1798432199000-1234567890abcdef1234567890abcdef'
assert run({'v':1,'op':'audio_inbox'})['ok']
assert run({'v':1,'op':'audio_receive','id':id})['ok']
assert run({'v':1,'op':'audio_list','day':'2026-12-28'})['ok']
assert run({'v':1,'op':'audio_read','device_id':id,'session_id':session,'day':'2026-12-28','after_index':3})['ok']
for d in [{'v':1,'op':'audio_list','day':'2026-02-30'},{'v':1,'op':'audio_read','device_id':id,'session_id':'../','day':'2026-12-28'},{'v':1,'op':'audio_read','device_id':id,'session_id':session,'day':'2026-12-28','after_index':4096},{'v':1,'op':'audio_receive','id':id,'destination':r'C:\x'},{'v':1,'op':'audio_play','id':id},{'v':1,'op':'send','recipient':id,'source':r'C:\clip.m4a','kind':'audio','mime':'audio/mp4'},{'v':1,'op':'send','recipient':id,'source':r'C:\clip.ojr','kind':'file','mime':'application/vnd.observatory.journal-v1'}]:
    assert not run(d)['ok']
print('PASS journal IPC: explicit signed day/session/clip receipt only, no path/raw playback/export and reserved kind/MIME generic fence')
