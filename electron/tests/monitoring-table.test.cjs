const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const React = require('react');
const esbuild = require('esbuild');
const electron = path.resolve(__dirname, '../src/iba');
const universal = process.env.IBA_RENDERER_DIR || path.resolve(__dirname, '../../../universal/frontend/src/app/containers/IBA');
const { JSDOM } = require(require.resolve('jsdom', { paths: [path.dirname(electron), universal] }));

function load(folder, file) {
  const code = esbuild.buildSync({entryPoints:[path.join(folder,file)],bundle:true,platform:'node',format:'cjs',
    write:false,packages:'external',loader:{'.js':'jsx','.css':'empty'},jsx:'automatic'}).outputFiles[0].text;
  const module = { exports: {} };
  const Box = ({ component = 'div', sx, ...props }) => React.createElement(component, props);
  new Function('module','exports','require',code)(module,module.exports,name =>
    name === '@mui/material/Box' ? Box : name.startsWith('@mui/') ? () => null : require(name));
  return module.exports;
}

function fixture() {
  const children = Array.from({length:100},(_,outer) => ({name:`[${outer}]`,type:'STRUCT',memAddress:`board-${outer}`,
    children:Array.from({length:50},(_,inner) => ({name:`item_${inner}`,type:'STRUCT',memAddress:`item-${outer}-${inner}`,
      children:Array.from({length:4},(_,leaf) => ({name:`value_${leaf}`,type:'INT',readable:true,
        memAddress:`value-${outer}-${inner}-${leaf}`,actualValue:'7'}))}))}));
  return {dbList:[{name:'XC_STATISTICS',dbNumber:26,memAddress:'DB26',values:[
    {name:'previous_boards',type:'ARRAY',memAddress:'boards',children},
    {name:'time',type:'DTL',readable:true,memAddress:'time',actualValue:'2026-11-26T14:30:45.123456789'},
    {name:'system_time',type:'DTL',readable:true,memAddress:'system',actualValue:'2026-11-26T14:31:00.000000001'},
  ]}]};
}

for (const [name,folder] of [['Electron',electron],['Universal',universal]]) {
  test(`${name}: Peek opens only the selected large DB branch and DTL displays whole seconds`,
    {skip:!fs.existsSync(path.join(folder,'MonitoringTable.js'))}, async () => {
    const dom = new JSDOM('<div id="root"></div>',{url:'http://localhost/'});
    const prior = {};
    for(const key of ['window','document','navigator','HTMLElement','IS_REACT_ACT_ENVIRONMENT']) {
      prior[key] = global[key]; global[key] = dom.window[key];
    }
    global.IS_REACT_ACT_ENVIRONMENT = true;
    dom.window.HTMLElement.prototype.scrollIntoView = () => {};
    const {createRoot} = require('react-dom/client');
    const {act} = require('react-dom/test-utils');
    const MonitoringTable = load(folder,'MonitoringTable.js').default;
    const {createPeekPayload} = load(folder,'peekItem.js');
    const data = fixture(), commands = [];
    const root = createRoot(dom.window.document.getElementById('root'));
    const props = {data,keyPath:['test-plc'],onSelectObject(){},onPeekItem:item=>commands.push(createPeekPayload(item))};
    const byLabel = label => [...dom.window.document.querySelectorAll('[aria-label]')].find(el=>el.getAttribute('aria-label')===label);
    const click = async label => {
      const button=byLabel(label);assert.ok(button,`Missing control: ${label}`);
      await act(async()=>button.dispatchEvent(new dom.window.MouseEvent('click',{bubbles:true})));
    };
    const rows = () => dom.window.document.querySelectorAll('.iba-db-row').length;
    try {
      await act(async()=>root.render(React.createElement(MonitoringTable,props)));
      assert.equal(rows(),1,'A closed DB does not mount its nested values');
      await click('Peek XC_STATISTICS (DB26)');
      assert.equal(rows(),4,'DB peek shows only the three immediate members');
      assert.ok(byLabel('Expand previous_boards'));
      assert.equal(byLabel('Peek [0]'),undefined,'Array elements remain unmounted');
      await click('Peek previous_boards');
      assert.equal(rows(),104,'Array peek mounts its 100 direct entries, not their 25,000 descendants');
      assert.equal(byLabel('Peek item_0'),undefined,'Nested structures remain unmounted');
      await click('Peek [0]');
      assert.equal(rows(),154,'Structure peek mounts only its 50 immediate structures');
      assert.equal(byLabel('Select value_0'),undefined,'Variables inside unopened structures remain unmounted');
      await click('Expand item_0');
      assert.equal(rows(),158,'Manual expansion still exposes the selected child variables');
      assert.ok(byLabel('Select value_0'));
      await click('Peek [0]');
      assert.equal(rows(),158,'Repeating Peek preserves branches the user deliberately opened');
      await act(async()=>root.render(React.createElement(MonitoringTable,{...props,
        focusRequest:{keyPath:['test-plc','dbList',0,'values',0,'children',99,'children',25,'children',3]}})));
      assert.ok(dom.window.document.querySelector('.is-focused-item'),'Focus navigation still opens the required ancestors');
      assert.ok(rows()<250,'Focus navigation does not expand sibling subtrees');
      assert.deepEqual(commands.map(c=>c.DBValue.memAddress),['DB26','boards','board-0','board-0']);
      assert.equal(commands[0].DBValue.type,'STRUCT');
      assert.equal(commands[1].DBValue.type,'ARRAY');
      assert.ok(commands.every(c=>!('children' in c.DBValue)),'Peek still sends only the selected object payload');
      assert.equal(byLabel('Reading for time').textContent,'2026-11-26T14:30:45');
      assert.equal(byLabel('Reading for system_time').textContent,'2026-11-26T14:31:00');
      assert.equal(data.dbList[0].values[1].actualValue,'2026-11-26T14:30:45.123456789','Display formatting preserves the acquired value');
      const failed = {...data,dbList:data.dbList.map(db=>({...db,values:db.values.map(value=>value.memAddress==='boards'
        ? {...value,packedInspection:{error:'Invalid meta type (0x20278000009A0013)'}} : value)}))};
      await act(async()=>root.render(React.createElement(MonitoringTable,{...props,data:failed})));
      assert.match(dom.window.document.querySelector('[role="alert"]').textContent,/Peek failed: Invalid meta type \(0x20278000009A0013\)/,'PLC refusal is visible without enabling raw inspection debugging');
      assert.equal(commands.length,4,'Displaying a PLC error does not retry or batch the array');
      await act(async()=>root.render(React.createElement(MonitoringTable,props)));
      assert.equal(dom.window.document.querySelector('[role="alert"]'),null,'Replacing a failed inspection clears its inline error');
    } finally {
      await act(async()=>root.unmount());dom.window.close();
      for(const key of Object.keys(prior))global[key]=prior[key];
    }
  });
}
