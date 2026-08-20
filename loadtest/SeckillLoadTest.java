import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纯抢票压测：环境全部预置好(用户已登录、券已建好、库存/缓存已预热、access token 已发放)，
 * 然后让 N 个用户同时发起秒杀请求，只统计从"同时开抢"到"所有请求返回"的耗时。
 *
 * 用法：java SeckillLoadTest <用户数> <库存> [baseUrl]
 *   例：java SeckillLoadTest 1000 100 http://127.0.0.1:8085
 *
 * 注意：需要先把 RabbitMQ、Redis、MySQL、后端服务都启动好。
 */
public class SeckillLoadTest {

    static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    static HttpClient client;

    static String BASE = "http://127.0.0.1:8085";
    static int N = 100;          // 并发用户数
    static int STOCK = 10;       // 库存

    static long voucherId = -1;
    static Long shopId = 1L;     // 复用已有店铺

    // 统计
    static AtomicInteger success = new AtomicInteger(0);
    static AtomicInteger fail = new AtomicInteger(0);
    static AtomicInteger notLogin = new AtomicInteger(0);
    static Set<String> successUsers = ConcurrentHashMap.newKeySet();
    static AtomicLong minResp = new AtomicLong(Long.MAX_VALUE);
    static AtomicLong maxResp = new AtomicLong(0);
    static AtomicLong sumResp = new AtomicLong(0);
    static AtomicInteger respCount = new AtomicInteger(0);

    public static void main(String[] args) throws Exception {
        if (args.length >= 1) N = Integer.parseInt(args[0]);
        if (args.length >= 2) STOCK = Integer.parseInt(args[1]);
        if (args.length >= 3) BASE = args[2];
        System.out.println("=== 纯抢票压测 ===");
        System.out.println("用户数=" + N + " 库存=" + STOCK + " 服务=" + BASE);

        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        // ---- 准备阶段(不计时) ----
        System.out.println("\n[准备] 创建秒杀券...");
        long t0 = System.currentTimeMillis();
        createVoucher();
        System.out.println("[准备] 券 id=" + voucherId + " (耗时 " + (System.currentTimeMillis() - t0) + "ms)");

        System.out.println("[准备] 注册并登录 " + N + " 个用户 + 发放 access token...");
        long prepStart = System.currentTimeMillis();
        List<User> users = prepareUsers();
        long prepEnd = System.currentTimeMillis();
        System.out.println("[准备] 完成，" + users.size() + " 个可用用户，准备耗时 " + (prepEnd - prepStart) + "ms");

        // ---- 纯抢票阶段(计时) ----
        System.out.println("\n[抢票] 倒计时 3 秒后同时开抢...");
        Thread.sleep(3000);

        CyclicBarrier barrier = new CyclicBarrier(users.size());
        CountDownLatch done = new CountDownLatch(users.size());
        ExecutorService pool = Executors.newFixedThreadPool(users.size());

        long start = System.currentTimeMillis();
        for (User u : users) {
            pool.submit(seckillTask(u, barrier, done));
        }
        done.await();
        long end = System.currentTimeMillis();
        pool.shutdown();
        pool.awaitTermination(30, TimeUnit.SECONDS);

        long totalMs = end - start;
        System.out.println("\n=========== 抢票结果 ==========");
        System.out.println("并发用户 : " + N);
        System.out.println("库存     : " + STOCK);
        System.out.println("抢票总耗时: " + totalMs + " ms  (" + (totalMs / 1000.0) + " s)  <== 纯抢票时间");
        System.out.println("成功下单 : " + success.get());
        System.out.println("被拒(库存/重复/令牌等): " + fail.get());
        System.out.println("未登录   : " + notLogin.get());
        System.out.println("一人一单(去重成功用户数): " + successUsers.size());
        System.out.println("响应时间 avg=" + (respCount.get() == 0 ? 0 : sumResp.get() / respCount.get())
                + "ms min=" + (minResp.get() == Long.MAX_VALUE ? 0 : minResp.get())
                + "ms max=" + maxResp.get() + "ms");
        if (totalMs > 0) {
            double qps = (double) (success.get() + fail.get() + notLogin.get()) / (totalMs / 1000.0);
            System.out.printf("实际吞吐(总请求数/秒): %.0f req/s%n", qps);
        }

        System.out.println("\n[校验] 查询 Redis 剩余库存 和 DB 落库订单数(见下一步骤)");
    }

    static class User {
        String phone;
        String token;
        String accessToken;
        User(String phone, String token, String accessToken) {
            this.phone = phone; this.token = token; this.accessToken = accessToken;
        }
    }

    static Callable<Long> seckillTask(User u, CyclicBarrier barrier, CountDownLatch done) {
        return () -> {
            try {
                barrier.await(); // 所有线程同时放行
                long reqStart = System.nanoTime();
                String body = doSeckill(u);
                long reqEnd = System.nanoTime();
                long ms = (reqEnd - reqStart) / 1_000_000;
                sumResp.addAndGet(ms); respCount.incrementAndGet();
                minResp.accumulateAndGet(ms, Math::min);
                maxResp.accumulateAndGet(ms, Math::max);

                if (body.contains("\"success\":true") || body.contains("\"success\":\"true\"")) {
                    // 秒杀接口返回 success=true 即抢到(订单号)
                    success.incrementAndGet();
                    successUsers.add(u.phone);
                } else {
                    fail.incrementAndGet();
                }
            } catch (Exception e) {
                fail.incrementAndGet();
            } finally {
                done.countDown();
            }
            return 0L;
        };
    }

    /** 创建秒杀券（含预热缓存 + 布隆过滤器 + 库存预热），走真实接口 */
    static void createVoucher() throws Exception {
        LocalDateTime begin = LocalDateTime.now().minusMinutes(1);
        LocalDateTime end = LocalDateTime.now().plusHours(2);
        String json = "{"
                + "\"shopId\":" + shopId + ","
                + "\"title\":\"压测秒杀券\","
                + "\"subTitle\":\"loadtest\","
                + "\"rules\":\"无\","
                + "\"payValue\":1,"
                + "\"actualValue\":100,"
                + "\"type\":1,"
                + "\"status\":1,"
                + "\"stock\":" + STOCK + ","
                + "\"beginTime\":\"" + begin.format(FMT) + "\","
                + "\"endTime\":\"" + end.format(FMT) + "\","
                + "\"allowedLevels\":null,"
                + "\"minLevel\":null"
                + "}";
        String resp = post("/voucher/seckill", json, null);
        voucherId = Long.parseLong(extractDataId(resp));
    }

    static String doSeckill(User u) throws Exception {
        String url = "/voucher-order/seckill/" + voucherId + "?accessToken=" + u.accessToken;
        return post(url, null, u.token);
    }

    /** 注册+登录+领token，并发放 access token；返回可用用户 */
    static List<User> prepareUsers() throws Exception {
        List<User> list = new ArrayList<>();
        long base = 18800000000L; // 11位手机号前缀 188 + 8位序号(共11位)
        int ok = 0;
        for (int i = 0; i < N; i++) {
            String phone = String.valueOf(base + (System.currentTimeMillis() % 10000000) + i);
            try {
                // 1. 发码（data 直接返回验证码）
                String codeResp = post("/user/code?phone=" + phone, null, null);
                String code = extractDataStr(codeResp);
                if (code == null) {
                    continue;
                }
                // 2. 登录，得到 token
                String loginResp = post("/user/login", "{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}", null);
                String token = extractDataStr(loginResp);
                if (token == null || token.isEmpty()) {
                    continue;
                }
                // 3. 发放 access token（GET 接口）
                String atResp = get("/voucher-order/seckill/token/" + voucherId, token);
                String accessToken = extractDataStr(atResp);
                if (accessToken == null || accessToken.isEmpty()) {
                    continue;
                }
                list.add(new User(phone, token, accessToken));
                ok++;
                if (ok % 200 == 0) System.out.println("[准备] 已就绪 " + ok + "/" + N);
            } catch (Exception e) {
                // 单用户失败跳过
            }
        }
        return list;
    }

    static String post(String path, String json, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(10));
        if (json != null) {
            b.header("Content-Type", "application/json");
            b.POST(HttpRequest.BodyPublishers.ofString(json));
        } else {
            b.POST(HttpRequest.BodyPublishers.noBody());
        }
        if (token != null) b.header("authorization", token);
        HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return r.body();
    }

    static String get(String path, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (token != null) b.header("authorization", token);
        HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return r.body();
    }

    static String extractDataStr(String body) {
        // 期望 {"success":true,...,"data":"xxx"}
        try {
            String d = body.replaceAll(".*\"data\"\\s*:\\s*\"?([^\",}]*)\"?.*", "$1");
            if (!d.equals(body)) return d;
        } catch (Exception ignored) {}
        return null;
    }

    static String extractDataId(String body) {
        Matcher m = Pattern.compile("\"data\"\\s*:\\s*\"?([0-9]+)\"?").matcher(body);
        if (m.find()) return m.group(1);
        throw new RuntimeException("无法解析 id: " + body);
    }
}
