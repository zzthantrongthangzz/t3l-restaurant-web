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
    assertEquals(TableKind.VIP, resumed.getPreferredKind());
    assertNull(resumed.getPreferredArea());
    assertNull(drafts.read(session, draft, 2L));
    assertNull(drafts.read(session, draft, null));
    assertNull(drafts.read(new MockHttpSession(), draft, 1L));

    form.setNote("Updated draft");
    form.setPreferredKind(null);
    assertNotEquals(draft, drafts.save(session, form, 2L, draft));
    var original = drafts.read(session, draft, 1L);
    assertEquals("Private draft", original.getNote());
    assertEquals(TableKind.VIP, original.getPreferredKind());
    assertEquals(draft, drafts.save(session, form, 1L, draft));
    var updated = drafts.read(session, draft, 1L);
    assertEquals("Updated draft", updated.getNote());
    assertNull(updated.getPreferredKind());
  }
}
