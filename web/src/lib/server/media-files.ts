import {join,isAbsolute} from 'node:path';
import {rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';

export function mediaRoot(){
  const dir=process.env.IMI_MEDIA_DIR;
  if(dir && isAbsolute(dir)) return dir;
  return process.env.IMI_USE_FIREBASE_EMULATORS==='true' ? join(tmpdir(),'imi-emulator-media') : '';
}
export const validMediaId=(id:string)=>/^[a-f0-9-]{36}$/.test(id);
export async function removeLocalReel(id:string){
  const root=mediaRoot();
  if(root && validMediaId(id)) await rm(join(root,id),{force:true});
}
