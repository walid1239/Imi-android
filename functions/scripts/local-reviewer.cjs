// Local emulator only. No production applications or credentials.
process.env.FIREBASE_AUTH_EMULATOR_HOST='127.0.0.1:9099';
const {initializeApp}=require('firebase-admin/app');
const {getAuth}=require('firebase-admin/auth');
async function main(){
  const email=process.argv[2];
  if(!email||!email.includes('@')) throw Error('Specify the local reviewer email.');
  const auth=getAuth(initializeApp({projectId:'demo-imi-playwright'}));
  const user=await auth.getUserByEmail(email);
  await auth.setCustomUserClaims(user.uid,{...user.customClaims,admin:true});
  console.log('Local emulator reviewer ready. Sign out, then sign in again.');
}
main().catch(()=>{console.error('Check the emulator and the existing local account email.');process.exitCode=1});
