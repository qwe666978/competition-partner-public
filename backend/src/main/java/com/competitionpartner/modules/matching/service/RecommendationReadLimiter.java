package com.competitionpartner.modules.matching.service;
import com.competitionpartner.common.ApiException;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class RecommendationReadLimiter {
    private final Clock clock;private final int limit;private final Map<Long,Window> reads=new LinkedHashMap<>();
    public RecommendationReadLimiter(Clock clock,@Value("${app.recommendations.reads-per-minute:30}") int limit){this.clock=clock;this.limit=limit;}
    private record Window(long minute,int count) {}
    public synchronized void check(long actor){
        long minute=Math.floorDiv(clock.millis(),60000);var old=reads.get(actor);
        int count=old!=null && old.minute()==minute?old.count():0;
        if(count>=limit)throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED","推荐读取过于频繁，请稍后手动重试");
        if(reads.size()>=4096){reads.entrySet().removeIf(e->e.getValue().minute()!=minute);if(reads.size()>=4096)reads.remove(reads.keySet().iterator().next());}
        reads.put(actor,new Window(minute,count+1));
    }
}
