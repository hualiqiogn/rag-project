import request from './request'

/**
 * MCP 开放能力管理接口（只读）
 *
 * 工具清单与调用日志都在 rag-ai 侧：rag-mcp-server 本身无库，
 * 调用记账表 mcp_call_log 落在 rag_ai。前端只接一个服务即可。
 */

// 工具清单（含累计调用次数）
export function listMcpTools() {
  return request.get('/ai/mcp/tools')
}

// 调用日志分页：params = { pageNum, pageSize, toolName, caller, status }
export function pageMcpLogs(params) {
  return request.get('/ai/mcp/logs', { params })
}
