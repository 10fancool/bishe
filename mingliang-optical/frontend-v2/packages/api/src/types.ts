/** 公共 API 层的渐进式类型定义：后续新接口优先使用这些类型。 */
export interface ApiResponse<T = unknown> {
  code: number
  msg: string
  data: T
}

export interface PageQuery {
  page?: number
  size?: number
}

export interface PageResult<T> {
  total: number
  list: T[]
}

export type OrderStatus =
  | 'PENDING_AUDIT'
  | 'PENDING_PAY'
  | 'PENDING_LAB'
  | 'LAB'
  | 'PENDING_QC'
  | 'PENDING_PICKUP'
  | 'FINISHED'
  | 'REFUND_REQUESTED'
  | 'REFUNDED'
  | 'CANCELLED'

export interface OrderSummary {
  orderNo: string
  storeId: number
  memberId: number
  status: OrderStatus
  totalAmount: number
  createTime?: string
  payDeadline?: string | null
  pendingAction?: 'PAY' | 'REFUND' | null
}

export interface AppointmentPayload {
  memberId: number
  storeId: number
  optometristId: number
  slotId: number
  requestId?: string
  source?: 'AGENT' | 'CUSTOMER' | 'CONSOLE'
  delegationReason?: string
}

export interface AgentMetrics {
  dateFrom: string
  dateTo: string
  chats: number
  sessions: number
  avgLatencyMs: number
  toolCalls: number
  toolChats: number
  toolSuccessRate: number | null
  successRate: number | null
  failedChats: number
  fallbackCount: number
  appointmentConversions: number
  conversionRate: number | null
}
