#!/usr/bin/env bash
set -euo pipefail
: "${ECJ_JAR:?ECJ compiler}"
: "${JSON_JAR:?org.json runtime}"
: "${RELAY_PROTOTYPE:?Actual Node identity backend source}"
cd "$(dirname "$0")/.."
tmp=$(mktemp -d);trap 'rm -rf "$tmp"' EXIT
base=src/dev/observatory/probe
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d "$tmp/classes" "$base/"{RelayCrypto,RelayRegistry,RelayPairing,RelayEndpoint}.java tests/dev/observatory/probe/RelayPairingIntegration.java
node --input-type=module - "$RELAY_PROTOTYPE" "$tmp" "$JSON_JAR" <<'JS'
import {pathToFileURL} from 'node:url';
import {join,resolve} from 'node:path';
import {readFileSync,writeFileSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
const [base,dir,jsonJar]=process.argv.slice(2),identity=await import(pathToFileURL(resolve(base,'src/identity.mjs'))),wire=await import(pathToFileURL(resolve(base,'src/wire.mjs')));
const put=(n,x)=>writeFileSync(join(dir,n+'.json'),JSON.stringify(x)),get=n=>JSON.parse(readFileSync(join(dir,n+'.json'),'utf8'));
const key=wire.newKey(),owner=identity.ownerAuthority(Date.now,{ownerPrivateKey:key.privateKey});put('offer',owner.offer());
const run=mode=>execFileSync('java',['-ea','-cp',join(dir,'classes')+':'+jsonJar,'dev.observatory.probe.RelayPairingIntegration',mode,dir],{stdio:'inherit'});
run('candidate');const c=get('candidate'),fingerprint=get('fingerprint').fingerprint;
put('approval',owner.approve(c,fingerprint,['relay:send','relay:receive','relay:stats']));
const now=Date.now(),e={v:1,owner_id:owner.pinned.id,origin:'https://synthetic-fixture.vercel.app',path:'/api/v1/relay',issued_ms:now,expires_ms:now+60000};
const signed=endpoint=>({endpoint,endpoint_sig:wire.sig(key.privateKey,'OBS1-ENDPOINT',endpoint)});
put('endpoint',signed(e));put('bad-endpoint',signed({...e,origin:'http://127.0.0.1'}));put('expired',signed({...e,issued_ms:now-10000,expires_ms:now-1}));
run('approval');
JS
