const { _electron: electron, expect }=require('@playwright/test');
const fs=require('node:fs'),path=require('node:path'),net=require('node:net');
const {once}=require('node:events');
(async()=>{
 const ip=process.argv[2];if(!ip)throw new Error('Usage: node tests/packaged-plc.cjs <PLC IP> (schema read only)');
 const listener=net.createServer().listen(0,'127.0.0.1');await once(listener,'listening');const port=listener.address().port;await new Promise(r=>listener.close(r));
 fs.mkdirSync('test-output',{recursive:true});const profile=fs.mkdtempSync(path.resolve('test-output','packaged-plc-'));
 fs.writeFileSync(path.join(profile,'application.properties'),'ws-port='+port+'\n');
 const application=await electron.launch({executablePath:process.env.IBA_TEST_EXE||path.resolve('release/win-unpacked/PLC analyzer.exe'),args:['--user-data='+profile],timeout:30000});
 try{
  const page=await application.firstWindow();
  await expect(page.getByText('Connected',{exact:true})).toBeVisible();
  for(const [index,octet] of ip.split('.').entries())await page.getByRole('textbox',{name:'IP address octet '+(index+1),exact:true}).fill(octet);
  await page.getByRole('button',{name:'Read PLC',exact:true}).click();
  await expect(page.getByText(ip,{exact:true}).first()).toBeVisible({timeout:20000});
  await expect(page.getByText('WAIT_FOR_COMMAND',{exact:true})).toBeVisible({timeout:30000});
  await page.getByRole('button',{name:'Upload session '+ip+' from device',exact:true}).click();
  await page.getByText(ip,{exact:true}).first().click();
  await expect.poll(()=>page.getByRole('button',{name:/Expand .*DB/}).count(),{timeout:15000}).toBeGreaterThan(0);
  await page.screenshot({path:'test-output/plc-connected.png'});
  console.log('PACKAGED_PLC_OK: '+ip+' connected; database tree rendered');
 }finally{await application.close();}
 const log=fs.readFileSync(path.join(profile,'logs/core.log'),'utf8');
 if(/InaccessibleObjectException|Public-key file not found/.test(log))throw new Error('Core resource/compatibility failure');
 console.log('No UUID-access or missing-key errors in core log');
})().catch(error=>{console.error(error);process.exitCode=1});

