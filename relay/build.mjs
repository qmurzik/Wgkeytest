import {readFile,mkdir,writeFile} from 'node:fs/promises';
const base=new URL('./',import.meta.url);
const source=await readFile(new URL('worker.mjs',base),'utf8');
const page=await readFile(new URL('page.html',base),'utf8');
const client=await readFile(new URL('phone.js',base),'utf8');
await mkdir(new URL('dist/',base),{recursive:true});
await writeFile(new URL('dist/worker.mjs',base),source.replace('export function createRelay','function createRelay')+'\nexport default createRelay('+JSON.stringify({page,client})+');\n');
console.log('Built relay/dist/worker.mjs');
