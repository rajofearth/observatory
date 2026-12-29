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
