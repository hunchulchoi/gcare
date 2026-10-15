import test from 'node:test';
import assert from 'node:assert/strict';
import {readdirSync,readFileSync} from 'node:fs';
import {join} from 'node:path';
const walk=dir=>readdirSync(dir,{withFileTypes:true}).flatMap(e=>e.isDirectory()?walk(join(dir,e.name)):[join(dir,e.name)]);
const tags=walk('src/main/webapp').filter(f=>f.endsWith('.html')).flatMap(file=>
  (readFileSync(file,'utf8').match(/<(?:script|link)\b[^>]*>/g)||[]).filter(t=>/(?:src|href)="https:\/\/cdn\.jsdelivr\.net\//.test(t)).map(tag=>({file,tag})));
test('templates load pinned CDN assets',()=>{assert.ok(tags.length>0);});
test('every CDN script and stylesheet is version pinned with SRI and anonymous CORS',()=>{
  for(const {file,tag} of tags){
    const url=tag.match(/(?:src|href)="([^"]+)"/)[1];
    assert.match(url,/\/npm\/(?:@[^/]+\/)?[^/@]+@\d+\.\d+\.\d+\//,`${file}: ${url} must be pinned`);
    assert.match(tag,/\bintegrity="sha384-[A-Za-z0-9+/]{64}"/,`${file}: ${url} needs sha384 integrity`);
    assert.match(tag,/\bcrossorigin="anonymous"/,`${file}: ${url} needs crossorigin`);
  }
});
test('the same CDN URL always carries the same integrity hash',()=>{
  const seen=new Map();
  for(const {tag} of tags){const url=tag.match(/(?:src|href)="([^"]+)"/)[1],hash=(tag.match(/integrity="([^"]+)"/)||[])[1];
    if(seen.has(url))assert.equal(hash,seen.get(url),url);else seen.set(url,hash);}
});
