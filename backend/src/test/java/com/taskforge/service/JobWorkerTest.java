package com.taskforge.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.taskforge.domain.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobWorkerTest {
    private final JobStore store=mock(JobStore.class);
    private final JsonCodec json=new JsonCodec(new ObjectMapper());
    private final TaskExecutor executor=new TaskExecutor(json);
    private final JobWorker worker=new JobWorker(store,executor,new SimpleMeterRegistry(),"test");
    private final Channel channel=mock(Channel.class);
    private final UUID id=UUID.randomUUID(), token=UUID.randomUUID();
    private Message msg(String body) {
        MessageProperties props=new MessageProperties();
        props.setDeliveryTag(7);
        return new Message(body.getBytes(StandardCharsets.UTF_8),props);
    }
    private WorkItem work(JobType type) {
        var j=new Job(id,"test",type,json.tree(Map.of("text","abc")),5,JobStatus.RUNNING,3,1,
                Instant.now(),Instant.now(),Instant.now(),null,Instant.now(),null,"test",null,null);
        return new WorkItem(j,UUID.randomUUID());
    }
    @Test void malformedDeliveryRejected() throws Exception {
        worker.handle(msg("not-a-job"),channel);
        verify(channel).basicReject(7,false);
        verifyNoInteractions(store);
    }
    @Test void duplicateDeliveryIsAcknowledgedWithoutExecution() throws Exception {
        when(store.claim(id,token,"test")).thenReturn(Optional.empty());
        worker.handle(msg(id+":"+token),channel);
        verify(store).claim(id,token,"test");
        verifyNoMoreInteractions(store);
        verify(channel).basicAck(7,false);
    }
    @Test void successfulJobCommitsBeforeAck() throws Exception {
        WorkItem item=work(JobType.CHECKSUM);
        when(store.claim(id,token,"test")).thenReturn(Optional.of(item));
        when(store.succeed(eq(item),any())).thenReturn(true);
        worker.handle(msg(id+":"+token),channel);
        var order=inOrder(store,channel);
        order.verify(store).claim(id,token,"test");
        order.verify(store).succeed(eq(item),any());
        order.verify(channel).basicAck(7,false);
    }
    @Test void taskFailureRecordedBeforeAck() throws Exception {
        WorkItem item=work(JobType.FAIL_ALWAYS);
        when(store.claim(id,token,"test")).thenReturn(Optional.of(item));
        when(store.fail(eq(item),anyString())).thenReturn(true);
        worker.handle(msg(id+":"+token),channel);
        var order=inOrder(store,channel);
        order.verify(store).claim(id,token,"test");
        order.verify(store).fail(eq(item),anyString());
        order.verify(channel).basicAck(7,false);
    }
    @Test void databaseExceptionTriggersRequeue() throws Exception {
        when(store.claim(id,token,"test")).thenThrow(new IllegalStateException("DB offline"));
        worker.handle(msg(id+":"+token),channel);
        verify(channel).basicNack(7,false,true);
        verify(channel,never()).basicAck(anyLong(),anyBoolean());
    }
}
