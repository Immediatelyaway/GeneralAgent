import { describe,expect,it } from 'vitest'
import { catalog,filterTools } from '../../src/features/agent/toolbox'

describe('toolbox',()=>{
  const col={name:'column',label:'提取 CSV 列',readOnly:true,category:'数据',acceptsInput:true}
  const stats={name:'stats',label:'统计',readOnly:true,category:'计算',acceptsInput:true}
  it('only offers executable recipes and respects category filters',()=>{
    expect(catalog([stats])).toEqual([stats])
    const entries=catalog([col,stats])
    expect(entries).toHaveLength(3)
    expect(filterTools(entries,'金额','组合流程')[0].name).toBe('flow')
    expect(filterTools(entries,'/STATS','计算')).toEqual([stats])
    expect(filterTools(entries,'CSV','数据')).toEqual([col])
    expect(catalog([col,{...stats,acceptsInput:false}])).toHaveLength(2)
  })
})
