# 三端按钮盘点（自动生成）

> 扫描时间：2026-12-06T10:35:22.670Z
> 文件数：42；可点击元素：191

## admin（72）

| 页面 | 元素 | 文案 | type | loading | disabled | 点击表达式 | 调用接口 | 护栏 |
|---|---|---|---|---|---|---|---|---|
| AdminLayout.vue | el-button | 重新同步菜单 | primary | Y |  | `syncMenus` |  |  |
| AdminLayout.vue | el-button | 重新同步菜单 |  | Y |  | `syncMenus` |  |  |
| Audit.vue | el-button | 刷新 | primary | Y |  | `load` |  |  |
| Audit.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Coupons.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Coupons.vue | el-button | 新建模板 | primary |  |  | `openCreate` |  |  |
| Coupons.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Coupons.vue | el-button | row.status === 1 ? '停用' : '启用' |  | Y |  | `toggle(row)` | coupon.toggleTemplate | 二次确认/消息反馈 |
| Coupons.vue | el-button | 取消 |  |  |  | `createVisible = false` |  |  |
| Coupons.vue | el-button | 创建 | primary | Y |  | `submitCreate` |  |  |
| Home.vue | el-button | 重试 | primary |  |  | `load` |  |  |
| Login.vue | el-button | denied.label | primary |  |  | `goTarget` |  |  |
| Login.vue | el-button | 进入总部管理端 | primary | Y |  | `submit` |  |  |
| Login.vue | button |  |  |  |  | `form = { username: d.u, password: '123456' }; denied = null` |  |  |
| Members.vue | el-button | 查询 | primary | Y |  | `search` |  |  |
| Members.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Members.vue | el-button | 详情 | primary |  |  | `openDetail(row)` | member.detail | loading |
| Members.vue | el-button | 调整积分 |  |  |  | `openAdjust(row)` |  |  |
| Members.vue | el-button | 重试 |  |  |  | `openDetail(current)` | member.detail | loading |
| Members.vue | el-button | 人工调整积分 | primary |  |  | `openAdjust(detail)` |  |  |
| Members.vue | el-button | 重试 |  |  |  | `loadPoints(current?.id)` | member.points | loading |
| Members.vue | el-button | 取消 |  |  |  | `adjustVisible = false` |  |  |
| Members.vue | el-button | 确认调整 | primary | Y |  | `submitAdjust` |  |  |
| Policies.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Policies.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Policies.vue | el-button | 调整 | primary |  |  | `openEdit(row)` |  |  |
| Policies.vue | el-button | 重试 |  |  |  | `loadHistory` |  |  |
| Policies.vue | el-button | 取消 |  |  |  | `editVisible = false` |  |  |
| Policies.vue | el-button | 确认调整 | primary | Y |  | `submitEdit` |  |  |
| Products.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Products.vue | el-button | 新增商品 | primary |  |  | `openSpu()` |  |  |
| Products.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Products.vue | el-button | 编辑 | primary |  |  | `openSpu(row.spu)` |  |  |
| Products.vue | el-button | 规格 |  |  |  | `openSkus(row)` |  |  |
| Products.vue | el-button | row.spu?.status === 1 ? '下架' : '上架' |  | Y |  | `toggleSpu(row)` | product.toggle | 二次确认/消息反馈 |
| Products.vue | el-button | 移除图片 | danger |  |  | `spuForm.image = ''` |  |  |
| Products.vue | el-button | 取消 |  |  |  | `spuVisible = false` |  |  |
| Products.vue | el-button | 保存 | primary | Y |  | `submitSpu` |  |  |
| Products.vue | el-button | 新增规格 | primary |  |  | `openSku()` |  |  |
| Products.vue | el-button | 重试 |  |  |  | `loadSkus` |  |  |
| Products.vue | el-button | 改价 | primary |  |  | `openSku(row)` |  |  |
| Products.vue | el-button | row.status === 1 ? '下架' : '上架' |  | Y |  | `toggleSku(row)` | product.toggleSku | 二次确认/消息反馈 |
| Products.vue | el-button | 取消 |  |  |  | `skuVisible = false` |  |  |
| Products.vue | el-button | 保存 | primary | Y |  | `submitSku` |  |  |
| Report.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Report.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Roles.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Roles.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Roles.vue | el-button | 菜单授权 | primary |  | Y | `openMenus(row)` | roles.menus<br>roles.roleMenus | 消息反馈 |
| Roles.vue | el-button | 取消 |  |  |  | `drawerVisible = false` |  |  |
| Roles.vue | el-button | 保存授权 | primary | Y |  | `save` |  |  |
| Slots.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Stores.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Stores.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Stores.vue | el-button | 验光师 | primary |  |  | `openOptometrists(row)` | store.optometrists | loading |
| Stores.vue | el-button | row.status === 1 ? '打烊' : '恢复营业' |  | Y |  | `toggleBusiness(row)` | store.status | 二次确认/消息反馈 |
| Stores.vue | el-button | 重试 |  |  |  | `openOptometrists(currentStore)` | store.optometrists | loading |
| Stores.vue | el-button | 生成号源 | primary |  |  | `openSlot(row)` |  |  |
| Stores.vue | el-button | 删除 | danger |  |  | `removeTemplate(index)` |  | 二次确认/消息反馈 |
| Stores.vue | el-button | 添加时段 |  |  |  | `addTemplate` |  |  |
| Stores.vue | el-button | 取消 |  |  |  | `slotVisible = false` |  |  |
| Stores.vue | el-button | 生成号源 | primary | Y |  | `submitSlotBatch` |  |  |
| Users.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Users.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Users.vue | el-button | 临时授权 | primary |  |  | `openGrant(row)` |  |  |
| Users.vue | el-button | 撤销临时 | danger |  | Y | `openRevoke(row)` |  | 消息反馈 |
| Users.vue | el-button | 强制下线 | danger | Y | Y | `forceLogout(row)` | userAdmin.forceLogout | 二次确认/消息反馈 |
| Users.vue | el-button | row.status === 1 ? '停用' : '启用' |  | Y | Y | `toggleStatus(row)` | userAdmin.status | 二次确认/消息反馈 |
| Users.vue | el-button | 取消 |  |  |  | `grantVisible = false` |  |  |
| Users.vue | el-button | 确认授权 | primary | Y |  | `submitGrant` |  |  |
| Users.vue | el-button | 取消 |  |  |  | `revokeVisible = false` |  |  |
| Users.vue | el-button | 确认撤销 | danger | Y |  | `submitRevoke` |  |  |

## console（74）

| 页面 | 元素 | 文案 | type | loading | disabled | 点击表达式 | 调用接口 | 护栏 |
|---|---|---|---|---|---|---|---|---|
| Appointments.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Appointments.vue | el-button | 刷新会员/验光师 |  | Y |  | `loadLookups` |  |  |
| Appointments.vue | el-button | 重试 | primary |  |  | `loadLookups` |  |  |
| Appointments.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Appointments.vue | el-button | 到店核销 | primary | Y |  | `checkin(row)` | appointment.checkin | 二次确认/消息反馈/loading |
| Appointments.vue | el-button | 改期 |  |  |  | `openReschedule(row)` |  |  |
| Appointments.vue | el-button | 取消 | danger | Y |  | `cancel(row)` | appointment.cancel | 二次确认/消息反馈/loading |
| Appointments.vue | el-button | 重试 | primary |  |  | `loadSlots` |  |  |
| Appointments.vue | el-button | 取消 |  |  |  | `rescheduleVisible = false` |  |  |
| Appointments.vue | el-button | 确认改期 | primary | Y |  | `confirmReschedule` |  |  |
| Inventory.vue | el-button | 查询 |  | Y |  | `onFilterChange` |  |  |
| Inventory.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Inventory.vue | el-button | 入库 / 预警 | primary |  |  | `openEdit(row)` |  |  |
| Inventory.vue | el-button | 取消 |  |  |  | `dialogVisible = false` |  |  |
| Inventory.vue | el-button | 保存 | primary | Y |  | `save` |  |  |
| Lab.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Lab.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Lab.vue | el-button | 详情 |  |  |  | `open(row)` |  |  |
| Lab.vue | el-button | 重试 |  |  |  | `loadDetail(detailNo)` | lab.detail | loading |
| Lab.vue | el-button | lab.status === 'DONE' ? '已全部完成' : '推进下一道' | primary | Y | Y | `advance` |  |  |
| Login.vue | el-button | denied.label | primary |  |  | `goTarget` |  |  |
| Login.vue | el-button | 进入门店工作台 | primary | Y |  | `submit` |  |  |
| Login.vue | button |  |  |  |  | `form = { username: d.u, password: '123456' }; denied = null` |  |  |
| Optometry.vue | el-button | 新建验光单 |  |  |  | `resetForm` |  |  |
| Optometry.vue | el-button | 重试 | primary |  |  | `searchMembers('')` | member.list | loading |
| Optometry.vue | el-button | 重试 |  |  |  | `loadHistory(member.id)` | optometry.byMember | loading |
| Optometry.vue | el-button | 查看 |  |  |  | `openRecord(row)` | optometry.detail | loading |
| Optometry.vue | el-button | 保存草稿 |  | Y |  | `saveDraft` |  |  |
| Optometry.vue | el-button | 提交验光单 | primary | Y |  | `submitForm` |  |  |
| Optometry.vue | el-button | 清空 |  |  |  | `resetForm` |  |  |
| Optometry.vue | el-button | 重试 |  |  |  | `loadDrafts` |  |  |
| Optometry.vue | el-button | 继续编辑 |  |  |  | `resumeDraft(row)` |  | 消息反馈 |
| Optometry.vue | el-button | 提交 | primary | Y |  | `submitDraftRow(row)` | optometry.submitDraft | 二次确认/消息反馈 |
| Optometry.vue | el-button | 丢弃 | danger | Y |  | `discardDraftRow(row)` | optometry.discardDraft | 二次确认/消息反馈 |
| Optometry.vue | el-button | 重试 |  |  |  | `openRecord({ id: detailNo })` | optometry.detail | loading |
| Orders.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Orders.vue | el-button | 清空筛选 |  |  |  | `resetFilters` |  |  |
| Orders.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Orders.vue | el-button | 详情 |  |  |  | `openDetail(row)` |  |  |
| Orders.vue | el-button | 审核通过 | primary | Y |  | `passAudit(row)` | order.audit | 二次确认/消息反馈/loading |
| Orders.vue | el-button | 驳回 | danger |  |  | `openReject(row)` |  |  |
| Orders.vue | el-button | 取镜核销 | primary |  |  | `openPickup(row)` |  |  |
| Orders.vue | el-button | 取消 |  |  |  | `shareVisible = false` |  |  |
| Orders.vue | el-button | 验证并调阅 | primary | Y |  | `redeemShare` |  |  |
| Orders.vue | el-button | 取消 |  |  |  | `pickupVisible = false` |  |  |
| Orders.vue | el-button | 确认核销 | primary | Y |  | `confirmPickup` |  |  |
| Orders.vue | el-button | 取消 |  |  |  | `auditVisible = false` |  |  |
| Orders.vue | el-button | 确认驳回 | danger | Y |  | `confirmReject` |  |  |
| Orders.vue | el-button | 重试 |  |  |  | `loadDetail(detailNo)` | order.detail<br>order.next | loading |
| Orders.vue | el-button | 跨店处方调阅 / 绑定 | primary |  |  | `openShare` |  |  |
| Orders.vue | el-button | 审核通过 | primary | Y |  | `passAudit(detail.order)` | order.audit | 二次确认/消息反馈/loading |
| Orders.vue | el-button | 驳回订单 | danger |  |  | `openReject(detail.order)` |  |  |
| Orders.vue | el-button | isRollback(target) ? '回退为' : '推进为' 「 orderStatus(target) 」 |  | Y |  | `advance(target)` | order.advance | 二次确认/消息反馈/loading |
| Review.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| Review.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Review.vue | el-button | canReviewRow(row) ? '复核' : '查看' |  |  |  | `open(row)` |  |  |
| Review.vue | el-button | 重试 |  |  |  | `loadDetail(detailNo)` | optometry.detail | loading |
| Review.vue | el-button | 通过复核 | primary | Y |  | `pass` |  |  |
| Review.vue | el-button | 驳回 | danger |  |  | `openReject` |  |  |
| Review.vue | el-button | 取消 |  |  |  | `rejectVisible = false` |  |  |
| Review.vue | el-button | 确认驳回 | danger | Y |  | `confirmReject` |  |  |
| ScheduleView.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| StaffGrants.vue | el-button | 刷新 |  | Y |  | `load` |  |  |
| StaffGrants.vue | el-button | 重试 |  |  |  | `load` |  |  |
| StaffGrants.vue | el-button | 临时授权 | primary |  |  | `openGrant(row)` |  |  |
| StaffGrants.vue | el-button | 撤销临时 | danger |  | Y | `revokeTemporary(row, temporaryRoles(row)[0]?.roleCode)` | userAdmin.revokeRole | 二次确认/消息反馈 |
| StaffGrants.vue | el-button | 单据复核授权 | primary |  |  | `openRxGrant(row)` |  |  |
| StaffGrants.vue | el-button | 取消 |  |  |  | `grantVisible = false` |  |  |
| StaffGrants.vue | el-button | 确认授权 | primary | Y |  | `submitGrant` |  |  |
| StaffGrants.vue | el-button | 取消 |  |  |  | `rxVisible = false` |  |  |
| StaffGrants.vue | el-button | 确认授权 | primary | Y |  | `submitRxGrant` |  |  |
| Todo.vue | el-button | 刷新 |  | Y |  | `refresh` |  |  |
| Todo.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Todo.vue | el-button | 重试 |  |  |  | `loadRecent` |  |  |

## customer（45）

| 页面 | 元素 | 文案 | type | loading | disabled | 点击表达式 | 调用接口 | 护栏 |
|---|---|---|---|---|---|---|---|---|
| AgentDrawer.vue | el-button | 发送 | primary | Y |  | `send()` | agent.chat | 消息反馈 |
| AuthDialog.vue | el-button | denied.label | primary |  |  | `goTarget` |  |  |
| AuthDialog.vue | button | 登录 |  |  |  | `tab = 'login'` |  |  |
| AuthDialog.vue | button | 注册 |  |  |  | `tab = 'register'` |  |  |
| AuthDialog.vue | el-button | 登录并继续 | primary | Y |  | `doLogin` |  |  |
| AuthDialog.vue | el-button | 注册并继续 | primary | Y |  | `doRegister` |  |  |
| StoreMapLive.vue | button | p.name |  |  |  | `!p.me && emit('pick', p.id)` |  |  |
| Booking.vue | el-button | location ? '重新定位' : '获取我的位置' |  | Y |  | `doLocate(false)` |  | 消息反馈 |
| Booking.vue | el-button | 重试 | primary | Y |  | `doLocate(false)` |  | 消息反馈 |
| Booking.vue | el-button | 重试 |  |  |  | `loadAvailability()` | publicStore.availability | loading |
| Booking.vue | el-button | 约最早号源 | primary | Y |  | `pickSlot(recommended, recommended.earliest)` |  |  |
| Booking.vue | el-button | 看最近有号的日期 |  | Y |  | `gotoNextDate` |  |  |
| Booking.vue | button |  |  |  | Y | `pickSlot(s, slot)` |  |  |
| Checkout.vue | button | 移除 |  |  |  | `removeItem(item.skuId)` |  |  |
| Checkout.vue | el-button | 重试 | primary |  |  | `loadStores` |  |  |
| Checkout.vue | el-button | 提交订单 · money(payableAmount) | primary | Y | Y | `submit` |  |  |
| Home.vue | el-button | 预约验光 | primary |  |  | `book` |  |  |
| Home.vue | el-button | 咨询配镜顾问 → | primary |  |  | `agentVisible = true` |  |  |
| Home.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Home.vue | el-button | 选择时段 | primary |  |  | `book` |  |  |
| Login.vue | el-button | denied.targetLabel | primary |  |  | `goTarget` |  |  |
| Login.vue | el-button | 登录 | primary | Y |  | `doLogin` |  |  |
| Login.vue | el-button | 注册 | primary | Y |  | `doRegister` |  |  |
| Login.vue | button |  |  |  |  | `fillDemo` |  |  |
| Messages.vue | el-button | 全部已读 |  | Y | Y | `readAll` |  |  |
| Messages.vue | el-button | 重试 |  |  |  | `load()` | notify.list | loading |
| Messages.vue | article |  |  |  |  | `openMessage(m)` | notify.readOne | 消息反馈/页面跳转 |
| OrderDetail.vue | el-button | 重试 |  |  |  | `load()` | order.detail | loading |
| OrderDetail.vue | el-button | 立即支付（模拟） | primary | Y | Y | `pay` |  |  |
| OrderDetail.vue | el-button | 刷新状态 |  | Y |  | `refresh` |  |  |
| Orders.vue | el-button | 重试 |  |  |  | `load()` | order.page<br>appointment.my | loading |
| Orders.vue | el-button | 去支付 | primary | Y | Y | `payOrder(o)` | order.pay | 二次确认/消息反馈 |
| Points.vue | el-button | 重试 |  |  |  | `load` |  |  |
| Report.vue | el-button | 跨店调阅 |  | Y |  | `createShare` |  |  |
| Report.vue | el-button | 问配镜顾问 | primary |  |  | `agentVisible = true` |  |  |
| Report.vue | button | share.code |  |  |  | `copyShareCode` |  |  |
| Report.vue | el-button | 我知道了 | primary |  |  | `shareVisible = false` |  |  |
| Shop.vue | button | 全部 |  |  |  | `category = ''` |  |  |
| Shop.vue | button | 镜架 |  |  |  | `category = 'FRAME'` |  |  |
| Shop.vue | button | 镜片 |  |  |  | `category = 'LENS'` |  |  |
| Shop.vue | el-button | 选最近门店 |  | Y |  | `pickNearest` |  |  |
| Shop.vue | el-button | 重试 |  |  |  | `loadStores` |  |  |
| Shop.vue | el-button | 重试 |  |  |  | `loadProducts` |  |  |
| Shop.vue | button | 问顾问 |  |  |  | `askAgent(p)` |  | 消息反馈 |
| Shop.vue | el-button | 加入清单 |  |  | Y | `pick(p, s)` |  |  |

## 未在 packages/api 定义的接口调用

无。
