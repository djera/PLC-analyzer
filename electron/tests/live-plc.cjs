const fs=require('node:fs'), path=require('node:path'), net=require('node:net'), zlib=require('node:zlib');
const {once}=require('node:events');
const WebSocket=require('ws');
const {CoreSupervisor}=require('../electron/core.cjs');
(async()=>{
 const ip=process.argv[2];if(!ip)throw new Error('Usage: node tests/live-plc.cjs <PLC IP> (reads schema only)');
 const listener=net.createServer().listen(0,'127.0.0.1');await once(listener,'listening');const port=listener.address().port;await new Promise(r=>listener.close(r));
 fs.mkdirSync('test-output',{recursive:true});const profile=fs.mkdtempSync(path.resolve('test-output','live-plc-'));fs.writeFileSync(path.join(profile,'application.properties'),'ws-port='+port+'\n');
 const supervisor=new CoreSupervisor({resourcePath:process.env.IBA_TEST_RESOURCES||path.resolve('resources'),userData:profile});
 let socket,timer;const uuid='electron-plc-diagnostic';
 try{
  const endpoint=await supervisor.start();socket=new WebSocket(endpoint);await once(socket,'open');
  const send=(identifier,data,extra={})=>socket.send(JSON.stringify({identifier,clientUUID:uuid,data,...extra}));
  const result=new Promise((resolve,reject)=>{
   const timeout=setTimeout(()=>reject(new Error('PLC schema not received within 45 seconds. Logs: '+profile)),45000);
   socket.on('message',raw=>{
    try{
     const message=JSON.parse(raw);
     if(message.identifier==='current-state'){
      const state=message.data.sessions?.[ip];if(state)console.log('PLC state:',JSON.stringify(state));
     }
     if(message.identifier==='request-data'&&message.dataType==='session'){
      const session=typeof message.data==='string'?JSON.parse(zlib.gunzipSync(Buffer.from(message.data,'base64'))):message.data;
      if(session.connected&&session.dbList?.length){clearTimeout(timeout);resolve({connected:session.connected,connectionState:session.connectionState,databases:session.dbList.length});}
     }
    }catch(error){clearTimeout(timeout);reject(error);}
   });
  });
  send('iba-connect',{currentSchema:0});send('iba-address-book',{ip});
  timer=setInterval(()=>send('request-data',undefined,{ip,type:'session'}),2000);
  console.log('LIVE_PLC_OK',JSON.stringify(await result));
 }finally{clearInterval(timer);socket?.terminate();await supervisor.stop();console.log('Core log:',path.join(profile,'logs/core.log'));}
 const log=fs.readFileSync(path.join(profile,'logs/core.log'),'utf8');
 if(/InaccessibleObjectException|Public-key file not found/.test(log))throw new Error('Core compatibility/resource regression in log');
})().catch(error=>{console.error(error);process.exitCode=1});

