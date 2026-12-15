import test from "node:test";
import assert from "node:assert/strict";
import {listNotifications,markNotificationRead} from "../src/api/notificationsApi.js";
import {requestJson} from "../src/api/httpClient.js";
import {toNotification,equipmentErrorMessage} from "../src/utils/equipmentData.js";
import {recalculationCommand} from "../src/utils/recalculationCommand.js";
globalThis.sessionStorage={getItem:()=>null};
test("Java notification array uses offset and retains dates",async()=>{
  const item={id:7,orderId:3,type:"ORDER_DATE_CHANGED",oldDate:"2026-12-20",newDate:"2026-12-21"};
  globalThis.fetch=async(path)=>{
    const url=new URL(path,"http://test");assert.equal(url.searchParams.get("offset"),"50");assert.equal(url.searchParams.has("afterId"),false);
    return new Response(JSON.stringify([item]),{status:200});
  };
  const result=await listNotifications({offset:50,limit:50});
  assert.equal(result.nextOffset,51);assert.equal(result.hasMore,false);assert.equal(toNotification(result.items[0]).oldDate,item.oldDate);
});
test("read accepts Java 204 response",async()=>{
  globalThis.fetch=async(path,options)=>{assert.equal(path,"/api/notifications/7/read");assert.equal(options.method,"POST");return new Response(null,{status:204});};
  assert.equal(await markNotificationRead(7),null);
});
test("root-level conflict details survive HTTP normalization",async()=>{
  globalThis.fetch=async()=>new Response(JSON.stringify({code:"SCHEDULE_INCONSISTENT",message:"overlap",planId:2,scheduledOperationId:8}),{status:409,headers:{"content-type":"application/json"}});
  await assert.rejects(requestJson("/api/planner/utilization"),error=>error.status===409 && error.details.planId===2 && error.details.scheduledOperationId===8);
});

test("started plan conflict is displayed in Russian without backend diagnostics or retry advice",async()=>{
  globalThis.fetch=async()=>new Response(JSON.stringify({code:"PLAN_ALREADY_STARTED",message:"plan already started: plan 19 started at 2026-12-15T10:57:47Z"}),{status:409,headers:{"content-type":"application/json"}});
  await assert.rejects(requestJson("/api/admin/work-centers/1/archive",{method:"POST"}),error=>{
    const message=equipmentErrorMessage(error,"Состояние изменилось. Повторите действие");
    assert.match(message,/Время начала.*уже наступило/);
    assert.match(message,/не изменены/);
    assert.doesNotMatch(message,/PLAN_ALREADY_STARTED|plan 19|2026-|Повторите|Код:/);
    assert.equal(error.code,"PLAN_ALREADY_STARTED");
    return true;
  });
});
test("uncertain recalculation survives reload with persisted Java key",()=>{
  const order={calculationState:"UNKNOWN",recalculationPreviousPlanId:12,recalculationCommandId:"persisted-key"};
  assert.equal(recalculationCommand(order,12,null).commandId,"persisted-key");
  const pending=recalculationCommand({},12,null);assert.equal(recalculationCommand({},12,pending).commandId,pending.commandId);
  assert.notEqual(recalculationCommand({},13,pending).commandId,pending.commandId);
});
