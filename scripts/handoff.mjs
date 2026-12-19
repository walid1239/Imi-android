import {existsSync,readFileSync,writeFileSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {parseEnv} from 'node:util';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
process.chdir(fileURLToPath(new URL('../',import.meta.url)));
const read=p=>readFileSync(p,'utf8');
const config='web/.env.local';
if(process.argv.includes('--init')&&!existsSync(config)){
  const template=read('web/.env.example').replace(/^CONTACTS_HMAC_SECRET=$/m,'CONTACTS_HMAC_SECRET='+randomBytes(32).toString('hex'));
  writeFileSync(config,template,{flag:'wx',mode:0o600});
  console.log('أنشئ ملف إعدادات محلي خاص. لا ترفعه إلى GitHub.');
}
let missing=0;
function check(ok,label){
  console.log((ok?'[OK] ':'[--] ')+label);
  if(!ok)missing++;
}
const project='imi-indroid';
check(JSON.parse(read('.firebaserc')).projects.default===project,'Firebase / '+project);
const pkg='com.walid.chat';
let android;
try{android=JSON.parse(read('app/google-services.json'));}catch{}
check(android?.project_info?.project_id===project && Array.isArray(android.client) &&
 android.client.some(c=>c?.client_info?.android_client_info?.package_name===pkg && c?.api_key?.some?.(k=>k?.current_key)),
 'app/google-services.json / '+pkg);
const env=existsSync(config)?parseEnv(read(config)):{};
check(existsSync(config),config);
const local=env.IMI_SELF_HOSTED==='true';
const result=spawnSync(process.execPath,['web/scripts/check-env.mjs'],{encoding:'utf8',
 env:{...env,CHECK_PRODUCTION_ENV:'true',VERCEL:local?'':'1'}});
check(result.status===0,local?'Self-hosted':'Vercel / Firebase');
if(result.stderr)console.log(result.stderr.trim());
check((env.CONTACTS_HMAC_SECRET||'').trim().length>=32,'CONTACTS_HMAC_SECRET');
const sender=env.NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID;
check(!!sender && env.NEXT_PUBLIC_FIREBASE_APP_ID?.startsWith('1:'+sender+':web:') &&
 (!android || String(android.project_info?.project_number)===sender) &&
 (local || env.GCP_PROJECT_NUMBER===sender),'تطابق أرقام المشروع');
check(/^https:\/\/[A-Za-z0-9.-]+\/?$/.test(process.env.IMI_API_BASE_URL||''),'IMI_API_BASE_URL');
check(['web-ci','android-build','firebase-deploy'].every(n=>existsSync('.github/workflows/'+n+'.yml')),'GitHub Actions');
console.log('فحص محلي فقط. لا يتصل بحساباتك ولا يتحقق من النشر.');
process.exitCode=missing?1:0;
