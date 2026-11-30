package t3l.restaurant.t3l_restaurant.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import t3l.restaurant.t3l_restaurant.dto.ReservationForm;
import t3l.restaurant.t3l_restaurant.entity.TableKind;

class ReservationDraftsTest {
  @Test
  void guestDraftBelongsToTheFirstCustomerWhoResumesIt() {
    var drafts = new ReservationDrafts();
    var session = new MockHttpSession();
    var form = new ReservationForm();
    form.setNote("Private draft");
    form.setPreferredKind(TableKind.VIP);
    form.setPreferredArea("Phòng VIP");
    String draft = drafts.save(session, form, null, null);

    var resumed = drafts.read(session, draft, 1L);
    assertEquals("Private draft", resumed.getNote());
    assertNull(resumed.getPreferredKind());
    assertNull(resumed.getPreferredArea());
    assertNull(drafts.read(session, draft, 2L));
    assertNull(drafts.read(session, draft, null));
    assertNull(drafts.read(new MockHttpSession(), draft, 1L));

    form.setNote("Updated draft");
    assertNotEquals(draft, drafts.save(session, form, 2L, draft));
    assertEquals("Private draft", drafts.read(session, draft, 1L).getNote());
    assertEquals(draft, drafts.save(session, form, 1L, draft));
    assertEquals("Updated draft", drafts.read(session, draft, 1L).getNote());
  }
}
