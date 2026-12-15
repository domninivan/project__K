import test from "node:test";
import assert from "node:assert/strict";
import {createServer} from "vite";
import React from "react";
import {renderToStaticMarkup} from "react-dom/server";
test("real notification and Gantt components render final Java shapes",async()=>{
 const server=await createServer({root:new URL("../",import.meta.url).pathname.replace(/^\/(.:)/,"$1"),server:{middlewareMode:true},appType:"custom"});
 try {
  const {default:ActionError}=await server.ssrLoadModule("/src/components/admin/ActionError.jsx");
  const alert=renderToStaticMarkup(React.createElement(ActionError,{title:"Станок не архивирован",message:"Данные не изменены."},React.createElement("button",null,"Перечитать станок")));
  assert.ok(alert.includes('role="alert"'));assert.ok(alert.includes("Станок не архивирован"));assert.ok(alert.includes("Данные не изменены."));assert.ok(alert.includes("Перечитать станок"));
  const {default:NotificationList}=await server.ssrLoadModule("/src/components/notifications/NotificationList.jsx");
  const html=renderToStaticMarkup(React.createElement(NotificationList,{items:[{id:1,orderId:2,type:"ORDER_DATE_CHANGED",oldDate:"2026-12-20",newDate:"2026-12-21"}]}));
  assert.ok(html.includes("20.12.2026"));assert.ok(html.includes("21.12.2026"));
  const {default:Gantt}=await server.ssrLoadModule("/src/components/equipment/EquipmentGantt.jsx");
  const schedule={from:"2026-12-14T00:00:00+03:00",to:"2026-12-15T00:00:00+03:00",timezone:"Europe/Moscow",workCenters:[{workCenterId:1,workCenterCode:"CUT-1",workingIntervals:[{startAt:"2026-12-14T09:00:00+03:00",endAt:"2026-12-14T18:00:00+03:00"}],operations:[{scheduledOperationId:1,orderId:2,operationType:"CUTTING",startAt:"2026-12-14T09:00:00+03:00",finishAt:"2026-12-14T10:00:00+03:00",planStatus:"ACCEPTED"}]}]};
  const chart=renderToStaticMarkup(React.createElement(Gantt,{schedule}));assert.ok(chart.includes("CUT-1"));assert.ok(chart.includes("14.12.2026"));
 } finally {await server.close();}
});
