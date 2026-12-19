import {test} from 'node:test';
import assert from 'node:assert/strict';
import {rankReels} from '../src/lib/reel-ranking.mjs';
const reel=(id,ownerUid=id)=>({id,ownerUid,createdAtMs:100,status:'approved',likesCount:0,commentsCount:0,viewsCount:0});
const rows=[reel('a','one'),reel('b','one'),reel('c','two')];
test('recommendations exclude pending and rejected content',()=>{
  assert.deepEqual(rankReels(['pending','rejected'].map(status=>({...reel(status),status}))),[]);
});
test('followed and liked authors get priority',()=>{
  assert.equal(rankReels(rows,{two:true})[0],'c');
  assert.equal(rankReels(rows,{},{c:true})[0],'c');
});
test('avoid back-to-back authors without changing the input',()=>{
  assert.deepEqual(rankReels(rows),['a','c','b']);
  assert.deepEqual(rows.map(r=>r.id),['a','b','c']);
});
test('unseen videos precede watched videos even for followed authors',()=>{
  assert.deepEqual(rankReels(rows,{two:true},{c:true},{c:true}),['a','b','c']);
});
test('recency and engagement break ties deterministically',()=>{
  assert.equal(rankReels([reel('a'),{...reel('b'),likesCount:4}])[0],'b');
  assert.equal(rankReels([reel('a'),{...reel('b'),createdAtMs:86400000}],{},{},{},86400000)[0],'b');
});
