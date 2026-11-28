package t3l.restaurant.t3l_restaurant.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import t3l.restaurant.t3l_restaurant.dto.CustomerAddressForm;
import t3l.restaurant.t3l_restaurant.dto.BookingOrderSummary;
import t3l.restaurant.t3l_restaurant.dto.CustomerProfileForm;
import t3l.restaurant.t3l_restaurant.dto.InvoiceCompanyForm;
import t3l.restaurant.t3l_restaurant.entity.DiningOrder;
import t3l.restaurant.t3l_restaurant.entity.DiningPayment;
import t3l.restaurant.t3l_restaurant.entity.Reservation;
import t3l.restaurant.t3l_restaurant.entity.UserAccount;
import t3l.restaurant.t3l_restaurant.repository.DiningOrderRepository;
import t3l.restaurant.t3l_restaurant.repository.DiningPaymentRepository;
import t3l.restaurant.t3l_restaurant.security.GoogleOAuthFlow;
import t3l.restaurant.t3l_restaurant.security.CustomerSession;
import t3l.restaurant.t3l_restaurant.service.CustomerAccountService;
import t3l.restaurant.t3l_restaurant.service.CustomerEmailVerificationService;
import t3l.restaurant.t3l_restaurant.service.EmailOtpService.VerificationException;
import t3l.restaurant.t3l_restaurant.service.PaymentIntentService;
import t3l.restaurant.t3l_restaurant.service.ReservationManagementService;
import t3l.restaurant.t3l_restaurant.service.ReservationService;

@Controller
@RequestMapping("/account")
public class CustomerAccountController {
  private static final String ACCOUNT = "redirect:/account";
  private static final String EMAIL = "redirect:/account#account-email";
  private static final String ADDRESSES = "redirect:/account/addresses";
  private final CustomerAccountService customers;
  private final ReservationService reservations;
  private final ReservationManagementService management;
  private final DiningOrderRepository diningOrders;
  private final DiningPaymentRepository diningPayments;
  private final GoogleOAuthFlow google;
  private final PaymentIntentService paymentIntents;
  private final t3l.restaurant.t3l_restaurant.service.VoucherService vouchers;
  private final CustomerEmailVerificationService emails;
  private final CustomerSession sessions;

  public CustomerAccountController(CustomerAccountService customers, ReservationService reservations,
      ReservationManagementService management, DiningOrderRepository diningOrders,
      DiningPaymentRepository diningPayments, GoogleOAuthFlow google, PaymentIntentService paymentIntents,
      t3l.restaurant.t3l_restaurant.service.VoucherService vouchers, CustomerEmailVerificationService emails,
      CustomerSession sessions) {
    this.customers = customers;
    this.reservations = reservations;
    this.management = management;
    this.diningOrders = diningOrders;
    this.diningPayments = diningPayments;
    this.google = google;
    this.paymentIntents = paymentIntents;
    this.vouchers=vouchers;
    this.emails = emails;
    this.sessions = sessions;
  }

  @ModelAttribute
  void privateResponse(HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Referrer-Policy", "no-referrer");
  }

  @GetMapping
  String account(Authentication authentication, HttpServletRequest request, Model model) {
    return renderProfile(customers.signedInCustomer(authentication), request, model);
  }

  @PostMapping
  String account(@Valid @ModelAttribute("profileForm") CustomerProfileForm form, BindingResult errors,
      Authentication authentication, HttpServletRequest request, Model model, RedirectAttributes redirect) {
    UserAccount account = customers.signedInCustomer(authentication);
    if (!errors.hasErrors()) {
      try {
        customers.updateProfile(account.getId(), form);
        redirect.addFlashAttribute("accountNotice", "Đã lưu thông tin tài khoản.");
        return ACCOUNT;
      } catch (IllegalArgumentException exception) {
        errors.rejectValue("phone", "phone.invalid", exception.getMessage());
      }
    }
    return renderProfile(account, request, model);
  }

  @PostMapping("/email/request")
  String requestEmail(@RequestParam(defaultValue = "") String email, @RequestParam(defaultValue = "") String password,
      Authentication authentication, HttpServletRequest request, RedirectAttributes redirect) {
    return emailAction(redirect, () -> emails.startProfile(request, customers.signedInCustomer(authentication), email, password));
  }

  @PostMapping("/email/verify")
  String verifyEmail(@RequestParam(defaultValue = "") String code, Authentication authentication,
      HttpServletRequest request, HttpServletResponse response, RedirectAttributes redirect) {
    return emailAction(redirect, () -> {
      var updated = emails.verifyProfile(request, customers.signedInCustomer(authentication), code);
      if (updated != null) {
        sessions.signIn(request, response, updated);
        redirect.addFlashAttribute("emailNotice", "Đã xác minh và lưu email.");
      }
    });
  }

  @PostMapping("/email/resend")
  String resendEmail(Authentication authentication, HttpServletRequest request, RedirectAttributes redirect) {
    return emailAction(redirect, () -> {
      emails.resendProfile(request, customers.signedInCustomer(authentication));
      redirect.addFlashAttribute("emailNotice", "Đã yêu cầu gửi mã mới.");
    });
  }

  @PostMapping("/email/cancel")
  String cancelEmail(HttpServletRequest request, RedirectAttributes redirect) {
    return emailAction(redirect, () -> emails.cancelProfile(request));
  }

  private String emailAction(RedirectAttributes redirect, Runnable action) {
    try {
      action.run();
    } catch (VerificationException exception) {
      redirect.addFlashAttribute("emailError", exception.getMessage());
    } catch (DataIntegrityViolationException exception) {
      redirect.addFlashAttribute("emailError", "Email đã được sử dụng cho tài khoản khác.");
    } catch (DataAccessException exception) {
      redirect.addFlashAttribute("emailError", "Chưa thể lưu hoặc xác minh email. Vui lòng thử lại.");
    }
    return EMAIL;
  }

  @PostMapping("/google/link")
  void googleLink(Authentication authentication,
      HttpServletRequest request, HttpServletResponse response) throws IOException {
    UserAccount account = customers.signedInCustomer(authentication);
    if (customers.profile(account).getGoogleSubject() != null) {
      response.sendRedirect(request.getContextPath() + "/account?google=already-linked");
    } else if (!google.startLink(account, request, response)) {
      response.sendRedirect(request.getContextPath() + "/account?google=failed");
    }
  }

  @GetMapping("/reservations")
  String reservations(@RequestParam(defaultValue = "upcoming") String tab, @RequestParam(required = false) String booking,
      Authentication authentication,
      Model model) {
    boolean past = "past".equals(tab);
    model.addAttribute("tab", past ? "past" : "upcoming");
    var bookings = reservations.customerBookings(customers.signedInCustomer(authentication).getId(), past);
    model.addAttribute("bookings", bookings);
    model.addAttribute("openBookingCode", booking);
    var orders = bookings.isEmpty() ? List.<DiningOrder>of()
        : diningOrders.findWithItemsByReservation_IdIn(bookings.stream().map(Reservation::getId).toList());
    var byBooking = orders.stream().collect(Collectors.toMap(order -> order.getReservation().getId(), Function.identity()));
    var payments = paymentsByOrder(orders);
    model.addAttribute("bookingOrders", bookings.stream().collect(Collectors.toMap(Reservation::getId, item -> {
      var order = byBooking.get(item.getId());
      return BookingOrderSummary.of(item, order, order == null ? null : payments.get(order.getId()));
    })));
    model.addAttribute("editablePreorders", past ? Set.of() : management.editablePreorders(bookings));
    model.addAttribute("addableOrders", bookings.stream()
        .filter(item -> item.getTable() != null && reservations.canAddMenuItems(item, byBooking.get(item.getId()), false))
        .map(Reservation::getId).collect(Collectors.toSet()));
    model.addAttribute("bookingDeposits", paymentIntents.customerDepositStatuses(bookings));
    return page(model, "reservations", "Lịch sử đặt bàn");
  }

  @GetMapping("/orders")
  String orders() {
    return "redirect:/account/reservations";
  }

  @GetMapping("/vouchers")
  String vouchers(@RequestParam(defaultValue = "available") String tab, Authentication authentication, Model model) {
    model.addAttribute("tab", switch (tab) {
      case "used", "expired" -> tab;
      default -> "available";
    });
    var buyer=customers.signedInCustomer(authentication);
    model.addAttribute("voucherOffers", "used".equals(tab) ? List.of() : vouchers.offers(buyer.getId(),"expired".equals(tab)));
    model.addAttribute("usedVouchers", "used".equals(tab) ? vouchers.used(buyer.getId()) : List.of());
    return page(model, "vouchers", "Ví voucher");
  }

  @GetMapping("/addresses")
  String addresses(Authentication authentication, Model model) {
    return renderAddresses(customers.signedInCustomer(authentication).getId(), null, model);
  }

  @GetMapping("/addresses/new")
  String addAddress(Authentication authentication, Model model) {
    model.addAttribute("addressForm", new CustomerAddressForm());
    return renderAddresses(customers.signedInCustomer(authentication).getId(), null, model);
  }

  @GetMapping("/addresses/{id}")
  String editAddress(@PathVariable Long id, Authentication authentication, Model model) {
    Long accountId = customers.signedInCustomer(authentication).getId();
    model.addAttribute("addressForm", customers.addressForm(customers.address(accountId, id)));
    return renderAddresses(accountId, id, model);
  }

  @PostMapping({"/addresses/new", "/addresses/{id}"})
  String saveAddress(@PathVariable(required = false) Long id,
      @Valid @ModelAttribute("addressForm") CustomerAddressForm form, BindingResult errors,
      Authentication authentication, Model model, RedirectAttributes redirect) {
    Long accountId = customers.signedInCustomer(authentication).getId();
    if (errors.hasErrors()) {
      if (id != null) customers.address(accountId, id);
      return renderAddresses(accountId, id, model);
    }
    customers.saveAddress(accountId, id, form);
    redirect.addFlashAttribute("accountNotice", "Đã lưu địa chỉ.");
    return ADDRESSES;
  }

  @PostMapping("/addresses/{id}/default")
  String defaultAddress(@PathVariable Long id, Authentication authentication, RedirectAttributes redirect) {
    customers.makeDefault(customers.signedInCustomer(authentication).getId(), id);
    redirect.addFlashAttribute("accountNotice", "Đã cập nhật địa chỉ mặc định.");
    return ADDRESSES;
  }

  @PostMapping("/addresses/{id}/delete")
  String deleteAddress(@PathVariable Long id, Authentication authentication, RedirectAttributes redirect) {
    customers.deleteAddress(customers.signedInCustomer(authentication).getId(), id);
    redirect.addFlashAttribute("accountNotice", "Đã xóa địa chỉ.");
    return ADDRESSES;
  }

  @GetMapping("/invoices")
  String invoices(@RequestParam(defaultValue = "list") String tab, Authentication authentication, Model model) {
    UserAccount account = customers.signedInCustomer(authentication);
    boolean company = "company".equals(tab);
    if (company) {
      model.addAttribute("companyForm", customers.companyForm(customers.profile(account)));
    } else {
      var invoices = diningOrders.findByReservation_CustomerIdAndStatusInOrderByOpenedAtDescIdDesc(
          account.getId(), List.of(DiningOrder.PAID));
      model.addAttribute("invoices", invoices);
      model.addAttribute("invoicePayments", paymentsByOrder(invoices));
    }
    return invoicePage(model, company);
  }

  @PostMapping("/invoices/company")
  String company(@Valid @ModelAttribute("companyForm") InvoiceCompanyForm form, BindingResult errors,
      Authentication authentication, Model model, RedirectAttributes redirect) {
    if (errors.hasErrors()) return invoicePage(model, true);
    customers.updateCompany(customers.signedInCustomer(authentication).getId(), form);
    redirect.addAttribute("tab", "company");
    redirect.addFlashAttribute("accountNotice", "Đã lưu thông tin công ty.");
    return "redirect:/account/invoices";
  }

  private String renderProfile(UserAccount account, HttpServletRequest request, Model model) {
    var profile = customers.profile(account);
    if (!model.containsAttribute("profileForm")) {
      model.addAttribute("profileForm", customers.profileForm(account, profile));
    }
    model.addAttribute("linkedGoogleEmail", profile.getGoogleEmail());
    model.addAttribute("accountEmail", account.getEmail());
    model.addAttribute("emailVerified", account.getEmailVerifiedAt() != null || (account.getEmail() != null
        && profile.getGoogleSubject() != null && account.getEmail().equalsIgnoreCase(profile.getGoogleEmail())));
    model.addAttribute("emailReauthWithGoogle", emails.usesGoogleReauthentication(account));
    model.addAttribute("emailVerification", emails.profileView(request.getSession(false), account));
    return page(model, "profile", "Tài khoản");
  }

  private String renderAddresses(Long accountId, Long id, Model model) {
    model.addAttribute("addresses", customers.addresses(accountId));
    model.addAttribute("addressId", id);
    return page(model, "addresses", "Địa chỉ");
  }

  private String invoicePage(Model model, boolean company) {
    model.addAttribute("tab", company ? "company" : "list");
    return page(model, "invoices", "Hóa đơn");
  }

  private Map<Long, DiningPayment> paymentsByOrder(List<DiningOrder> orders) {
    if (orders.isEmpty()) return Map.of();
    return diningPayments.findByOrder_IdIn(orders.stream().map(DiningOrder::getId).toList()).stream()
        .collect(Collectors.toMap(payment -> payment.getOrder().getId(), Function.identity()));
  }

  private String page(Model model, String section, String title) {
    model.addAttribute("section", section);
    model.addAttribute("pageTitle", title);
    return "account/panel";
  }
}
