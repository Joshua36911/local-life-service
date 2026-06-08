  --1参数列表
  --1.1 优惠卷id
  local voucherId = ARGV[1]
  --1.2 用户id
  local userId = ARGV[2]
  --1.3 订单id
  local orderId = ARGV[3]

  --2.数据key
  --2.1 库存key
  local stockKey = 'seckill:stock'..voucherId
  --2.2 订单key
  local orderKey = 'seckill:order'..voucherId

  --3 脚本业务
  --3.1判断库存是否充足 get stockKey
  if (tonumber(redis.call('get',stockKey))<=0) then
      --库存不足返回1
      return 1
  end

  --3.2判断用户是否下单
  if ((redis.call('sismember',orderKey,userId))==1) then
      --存在用户重复下单返回2
      return 2
  end
  --3.4 扣库存 incrby stockKey -1
  redis.call('incrby',stockKey,-1)
  --3.5 下单（保存用户）
  redis.call('sadd',orderKey,userId)
  --3.6 发送消息到队列
  redis.call('xadd','stream.orders','*','useId',userId,'voucherId',voucherId,'id',orderId)
  return 0