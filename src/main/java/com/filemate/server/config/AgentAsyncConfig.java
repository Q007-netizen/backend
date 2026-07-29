package com.filemate.server.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class AgentAsyncConfig {

    private static final AtomicInteger HEARTBEAT_THREAD_SEQUENCE = new AtomicInteger();

    @Bean(name = "agentTaskExecutor")
    public Executor agentTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("filemate-agent-");
        executor.initialize();
        return executor;
    }

    /**
     * 所有 SSE 会话共享少量调度线程，单个会话只注册一个可取消的轻量心跳任务。
     */
    @Bean(name = "agentHeartbeatScheduler", destroyMethod = "shutdown")
    public ScheduledExecutorService agentHeartbeatScheduler() {
        ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(
                2,
                runnable -> {
                    Thread thread = new Thread(
                            runnable,
                            "filemate-agent-heartbeat-"
                                    + HEARTBEAT_THREAD_SEQUENCE.incrementAndGet()
                    );
                    thread.setDaemon(true);
                    return thread;
                }
        );
        // 会话完成后立即从调度队列移除，避免取消任务长期占用内存。
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }
}
