package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** No real DNS or HTTP. Controlled lookup isolates timeout, capacity and cancellation behavior. */
class OutboundDnsResolverTest {
    private static InetAddress[] publicAnswer() throws UnknownHostException { return new InetAddress[]{InetAddress.getByAddress(new byte[]{8,8,8,8})}; }
    private static void unavailable(ApiException error) {
        assertEquals(503,error.status().value()); assertEquals("LINK_VERIFICATION_UNAVAILABLE",error.code());
    }
    @Test void lookupReceivesOnlyTheSuppliedHostAndReturnsItsAddresses() throws Exception {
        var seen=new AtomicReference<String>();
        try(var resolver=new OutboundDnsResolver(500,host -> {seen.set(host);return publicAnswer();})) {
            assertEquals("8.8.8.8",resolver.resolve("example.org")[0].getHostAddress()); assertEquals("example.org",seen.get());
        }
    }
    @Test void nullEmptyOrPartiallyMissingAnswersAreUnavailableRatherThanVerified() {
        for(InetAddress[] answer:Arrays.asList(null,new InetAddress[0],new InetAddress[]{null})) {
            try(var resolver=new OutboundDnsResolver(500,host -> answer)) { unavailable(assertThrows(ApiException.class,() -> resolver.resolve("example.org"))); }
        }
    }
    @Test void lookupFailureDoesNotLeakProviderDetailsOrBecomeAUsableUrl() {
        try(var resolver=new OutboundDnsResolver(500,host -> {throw new UnknownHostException("sensitive-provider-details");})) {
            var failure=assertThrows(ApiException.class,() -> resolver.resolve("example.org")); unavailable(failure);
            assertFalse(failure.getMessage().contains("sensitive-provider-details")); assertFalse(failure.getMessage().contains("example.org"));
        }
    }
    @Test void timeoutReturnsPromptlyEvenIfTheUnderlyingOsStyleLookupIgnoresInterrupts() throws Exception {
        var release=new CountDownLatch(1); var entered=new CountDownLatch(1);
        try(var resolver=new OutboundDnsResolver(100,host -> {
            entered.countDown();
            while(release.getCount()>0) try {release.await();} catch(InterruptedException ignored) { /* Simulate an uninterruptible provider. */ }
            return publicAnswer();
        })) {
            long started=System.nanoTime(); unavailable(assertThrows(ApiException.class,() -> resolver.resolve("example.org")));
            assertTrue(entered.await(1,TimeUnit.SECONDS)); assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)<2000);
        } finally { release.countDown(); }
    }
    @Test void saturatedRequestsHaveAtMostTwoDaemonLookupsAndAllFailClosedWithinTheBudget() throws Exception {
        var release=new CountDownLatch(1); var entered=new CountDownLatch(2); var gate=new CyclicBarrier(12);
        var active=new AtomicInteger();var maximum=new AtomicInteger();var started=new AtomicInteger();var allDaemon=new AtomicBoolean(true);
        var callers=Executors.newFixedThreadPool(11);
        try(var resolver=new OutboundDnsResolver(800,host -> {
            started.incrementAndGet();int count=active.incrementAndGet();maximum.accumulateAndGet(count,Math::max);
            if(!Thread.currentThread().isDaemon()) allDaemon.set(false);entered.countDown();
            try {while(release.getCount()>0) try {release.await();} catch(InterruptedException ignored) { /* Provider may ignore cancellation. */ }
                return publicAnswer();
            } finally {active.decrementAndGet();}
        })) {
            var pending=new ArrayList<Future<ApiException>>();
            for(int i=0;i<11;i++) pending.add(callers.submit(() -> {gate.await(3,TimeUnit.SECONDS);return assertThrows(ApiException.class,() -> resolver.resolve("example.org"));}));
            gate.await(3,TimeUnit.SECONDS);assertTrue(entered.await(2,TimeUnit.SECONDS));
            for(var future:pending) unavailable(future.get(3,TimeUnit.SECONDS));
            assertEquals(2,started.get());assertEquals(2,maximum.get());assertTrue(allDaemon.get());
        } finally {release.countDown();callers.shutdownNow();}
    }
    @Test void closedResolverRejectsNewRequestsWithoutCallingTheLookup() {
        var called=new AtomicBoolean();var resolver=new OutboundDnsResolver(100,host -> {called.set(true);return publicAnswer();});resolver.close();
        unavailable(assertThrows(ApiException.class,() -> resolver.resolve("example.org")));assertFalse(called.get());
    }
    @Test void interruptedCallerPreservesItsInterruptStatusAndDoesNotReturnAResult() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var interrupted=new AtomicBoolean();var result=new CompletableFuture<ApiException>();
        try(var resolver=new OutboundDnsResolver(5000,host -> {
            entered.countDown();
            while(release.getCount()>0) try {release.await();} catch(InterruptedException ignored) { /* Provider may ignore cancellation. */ }
            return publicAnswer();
        })) {
            var caller=new Thread(() -> {try{resolver.resolve("example.org");result.completeExceptionally(new AssertionError("Interrupted lookup returned a result"));}
                catch(ApiException error){interrupted.set(Thread.currentThread().isInterrupted());result.complete(error);}},"test-outbound-interrupted-caller");
            caller.start();
            try {assertTrue(entered.await(2,TimeUnit.SECONDS));caller.interrupt();unavailable(result.get(2,TimeUnit.SECONDS));assertTrue(interrupted.get());}
            finally {release.countDown();caller.interrupt();caller.join(2000);assertFalse(caller.isAlive());}
        } finally {release.countDown();}
    }
}
