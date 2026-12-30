package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import jakarta.annotation.PreDestroy;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** DNS only: a small bounded pool limits resources even when the OS lookup cannot be interrupted. */
@Component
public class OutboundDnsResolver implements AutoCloseable {
    @FunctionalInterface interface Lookup { InetAddress[] resolve(String host) throws UnknownHostException; }
    private final ThreadPoolExecutor executor;
    private final Lookup lookup;
    private final int timeoutMillis;
    @Autowired
    public OutboundDnsResolver(@Value("${app.outbound-links.dns-timeout-ms:2000}") int timeoutMillis) {
        this(timeoutMillis,InetAddress::getAllByName);
    }
    OutboundDnsResolver(int timeoutMillis,Lookup lookup) {
        if (timeoutMillis<1 || timeoutMillis>10_000) throw new IllegalArgumentException("Invalid DNS timeout configuration");
        this.timeoutMillis=timeoutMillis; this.lookup=lookup;
        var number=new AtomicInteger();
        executor=new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8),task -> {
            var thread=new Thread(task,"outbound-dns-"+number.incrementAndGet());
            thread.setDaemon(true); return thread;
        },new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
    }
    public InetAddress[] resolve(String host) {
        Future<InetAddress[]> task=null;
        try {
            task=executor.submit(() -> lookup.resolve(host));
            InetAddress[] addresses=task.get(timeoutMillis,TimeUnit.MILLISECONDS);
            if (addresses==null || addresses.length==0) throw unavailable();
            for (InetAddress address:addresses) if (address==null) throw unavailable();
            return addresses;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw unavailable();
        } catch (ExecutionException | TimeoutException | RejectedExecutionException e) {
            throw unavailable();
        } finally {
            if (task!=null && !task.isDone()) {
                task.cancel(true);
                if (task instanceof Runnable queued) executor.remove(queued);
            }
        }
    }
    static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"LINK_VERIFICATION_UNAVAILABLE","暂时无法核实目标域名，请稍后重试");
    }
    @Override @PreDestroy public void close() { executor.shutdownNow(); }
}
