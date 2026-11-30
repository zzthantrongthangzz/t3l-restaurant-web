package t3l.restaurant.t3l_restaurant.controller;

import java.beans.PropertyEditorSupport;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;
import t3l.restaurant.t3l_restaurant.dto.InputFormats;

@ControllerAdvice(assignableTypes = {WebController.class, StaffController.class, ReservationLookupController.class})
class BookingInputAdvice {
  @InitBinder({"form", "bookingForm", "reservationUpdateForm", "changeForm", "guests"})
  void bindGuestCount(WebDataBinder binder) {
    var editor = new PropertyEditorSupport() {
      @Override
      public void setAsText(String text) {
        setValue(InputFormats.parseGuestCount(text));
      }
    };
    if ("guests".equals(binder.getObjectName())) {
      binder.registerCustomEditor(Integer.class, editor);
      binder.registerCustomEditor(int.class, editor);
    } else {
      binder.registerCustomEditor(Integer.class, "guests", editor);
    }
  }
}
