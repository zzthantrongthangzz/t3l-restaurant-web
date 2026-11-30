package t3l.restaurant.t3l_restaurant.service;

import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;
import t3l.restaurant.t3l_restaurant.entity.PaymentIntent;
import t3l.restaurant.t3l_restaurant.repository.PaymentIntentRepository;

import static org.mockito.Mockito.*;

class SepayPollingTest {
  @Test
  void sendsEachIncomingTransferToVerificationWithTheRestaurantTimeZone() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/transactions", exchange -> {
      var body = """
          {"data":[
            {"id":"first","transaction_date":"2032-02-13T03:59:57Z","account_number":"012345",
             "amount_in":490000,"amount_out":0,"code":"T3LQAREVIEW1","transfer_type":"in"},
            {"id":"second","transaction_date":"2032-02-13T10:59:59+07:00","account_number":"012345",
             "amount_in":500000,"amount_out":0,"code":"T3LQAREVIEW1","transfer_type":"in"}
          ]}
          """.getBytes(StandardCharsets.UTF_8);
      try (exchange) {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
      }
    });
    server.start();
    try {
      var intents = mock(PaymentIntentRepository.class);
      var verification = mock(PaymentVerificationService.class);
      var properties = mock(SepayProperties.class);
      var schedule = mock(ReservationSchedule.class);
      var now = LocalDateTime.of(2032, 2, 13, 11, 0);
      var zone = ZoneId.of("Asia/Ho_Chi_Minh");
      when(schedule.getClock()).thenReturn(Clock.fixed(now.atZone(zone).toInstant(), zone));
      when(properties.paymentReady()).thenReturn(true);
      when(properties.apiToken()).thenReturn("test-token");
      when(properties.apiBaseUrl()).thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
      var intent = new PaymentIntent("T3LQAREVIEW1", PaymentIntent.DEPOSIT, 3L, null,
          BigDecimal.valueOf(500000), now.minusMinutes(1), now.plusMinutes(1));
      ReflectionTestUtils.setField(intent, "id", 7L);
      when(intents.findPollableAfter(now.minusHours(24), 0L, PaymentIntent.AMOUNT_MISMATCH, PageRequest.of(0, 12)))
          .thenReturn(List.of(intent));
      var settled = new PaymentIntent("T3LQAREVIEW1", PaymentIntent.DEPOSIT, 4L, null,
          BigDecimal.valueOf(500000), now.minusMinutes(2), now.plusMinutes(1));
      ReflectionTestUtils.setField(settled, "id", 8L);
      settled.markReceived("settled", "settled", "012345", "T3LQAREVIEW1", now.minusMinutes(1), now, false);
      when(intents.findSettledPollableAfter(now.minusHours(24), 0L, PageRequest.of(0, 2))).thenReturn(List.of(settled));

      new SepayPollingService(RestClient.builder(), intents, verification, properties, schedule).poll();

      var calls = inOrder(verification);
      calls.verify(verification).process(7L, transfer("first", 490000, now.minusSeconds(3)), false);
      calls.verify(verification).process(7L, transfer("second", 500000, now.minusSeconds(1)), false);
      calls.verify(verification).process(8L, transfer("second", 500000, now.minusSeconds(1)), false);
    } finally {
      server.stop(0);
    }
  }

  private PaymentVerificationService.Incoming transfer(String id, long amount, LocalDateTime at) {
    return new PaymentVerificationService.Incoming(id, null, "012345", "in", BigDecimal.valueOf(amount),
        BigDecimal.ZERO, " T3LQAREVIEW1", at);
  }
}
