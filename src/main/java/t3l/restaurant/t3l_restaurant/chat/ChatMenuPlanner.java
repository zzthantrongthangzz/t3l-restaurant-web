package t3l.restaurant.t3l_restaurant.chat;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import t3l.restaurant.t3l_restaurant.dto.PreorderForm;
import t3l.restaurant.t3l_restaurant.entity.Dish;
import t3l.restaurant.t3l_restaurant.service.BookingException;

final class ChatMenuPlanner {
  private enum Course {
    STARTER("Khai vị"), MAIN("Món chính"), DRINK("Đồ uống"), DESSERT("Tráng miệng");
    private final String label;
    Course(String label) { this.label = label; }
  }

  record Line(long id, String name, String image, String course, BigDecimal price, int quantity,
              BigDecimal amount) implements Serializable {}
  record Meal(String label, List<Line> lines, BigDecimal total, BigDecimal perGuest, BigDecimal remaining,
              boolean complete) implements Serializable {
    Map<Long,Integer> quantities() {
      var counts = new LinkedHashMap<Long,Integer>();
      lines.forEach(line -> counts.put(line.id(), line.quantity()));
      return Map.copyOf(counts);
    }
  }
  private record Bundle(List<Line> lines, BigDecimal total, int courses) {}
  private static final Comparator<Bundle> BY_PRICE = Comparator.comparing(Bundle::total);
  private static final int COURSE_CHOICES = 8;

  private ChatMenuPlanner() {}

  static List<Meal> suggest(List<Dish> catalog, ChatIntent intent, Set<Long> removed) {
    var eligible = catalog.stream().filter(dish -> eligible(dish, intent) && !removed.contains(dish.getId())).toList();
    String taste = intent.preference();
    var groups = new EnumMap<Course, List<Bundle>>(Course.class);
    for (Course course : Course.values()) {
      var choices = eligible.stream().filter(dish -> course(dish) == course).toList();
      if ((course == Course.MAIN || course == Course.STARTER) && !taste.isBlank()) {
        var matching = choices.stream().filter(dish -> matches(dish, taste)).toList();
        if (!matching.isEmpty()) choices = matching;
      }
      int portions = course == Course.MAIN || course == Course.DRINK ? intent.guests() : (intent.guests() + 1) / 2;
      groups.put(course, options(choices, course, portions));
    }

    var feasible = new ArrayList<Bundle>();
    combine(List.copyOf(groups.values()), 0, new Bundle(List.of(), BigDecimal.ZERO, 0), intent.budget(), feasible);
    var best = feasible.stream().filter(bundle -> bundle.lines().stream().anyMatch(line -> line.course().equals(Course.MAIN.label)))
        .toList();
    if (best.isEmpty()) return List.of();
    int coverage = best.stream().mapToInt(Bundle::courses).max().orElseThrow();
    best = best.stream().filter(bundle -> bundle.courses() == coverage).sorted(BY_PRICE).toList();

    var plans = new ArrayList<Meal>();
    var economical = best.getFirst();
    plans.add(meal("Tiết kiệm", economical, intent));
    var ample = best.stream().max(Comparator.comparingInt((Bundle option) -> option.lines().size()).thenComparing(BY_PRICE))
        .orElseThrow();
    var target = economical.total().add(ample.total()).divide(BigDecimal.valueOf(2));
    best.stream().filter(option -> !option.equals(economical) && !option.equals(ample))
        .min(Comparator.comparing(option -> option.total().subtract(target).abs()))
        .ifPresent(option -> plans.add(meal("Cân bằng", option, intent)));
    if (!ample.equals(economical)) plans.add(meal("Phong phú", ample, intent));
    return List.copyOf(plans);
  }

  static Meal selected(List<Dish> catalog, ChatIntent intent, Map<Long,Integer> quantities) {
    var lines = new ArrayList<Line>();
    if (quantities.size() > PreorderForm.MAX_DISHES) throw new BookingException("preorderQuantities", "Chỉ được chọn tối đa 30 loại món.");
    for (var entry : quantities.entrySet()) {
      if (entry.getValue() < 1 || entry.getValue() > PreorderForm.MAX_QUANTITY) {
        throw new BookingException("preorderQuantities", "Số lượng mỗi món phải từ 1 đến 20 phần.");
      }
      var dish = catalog.stream().filter(item -> item.getId().equals(entry.getKey())).findFirst()
          .orElseThrow(() -> new BookingException("preorderQuantities", "Một món đã hết hoặc ngừng bán. Hãy chọn lại thực đơn."));
      if (!eligible(dish, intent)) throw new BookingException("preorderQuantities", "Thực đơn đang chọn có món chưa phù hợp với yêu cầu ăn uống.");
      lines.add(line(dish, course(dish), entry.getValue()));
    }
    var bundle = new Bundle(lines.stream().sorted(Comparator.comparingInt(line -> categoryOrder(line.course()))).toList(),
        lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add),
        (int) lines.stream().map(Line::course).distinct().count());
    if (intent.budget() != null && bundle.total().compareTo(intent.budget()) > 0) {
      throw new BookingException("preorderQuantities", "Thực đơn đang chọn vượt ngân sách. Hãy giảm số lượng hoặc chọn phương án khác.");
    }
    return meal("Thực đơn đang chọn", bundle, intent);
  }

  private static int categoryOrder(String label) {
    for (Course course : Course.values()) if (course.label.equals(label)) return course.ordinal();
    return Course.values().length;
  }

  private static boolean eligible(Dish dish, ChatIntent intent) {
    if (!dish.isAvailable() || !dish.isPublished() || dish.getId() == null || dish.getPrice().signum() < 0) return false;
    String metadata = metadata(dish);
    return switch (intent.preference()) {
      case "chay" -> matches(dish, "chay") || matches(dish, "vegetarian") || matches(dish, "vegan");
      case "mild" -> !ChatIntent.token(metadata, "cay") && !ChatIntent.token(metadata, "ot");
      case "no-alcohol" -> course(dish) != Course.DRINK || !(ChatIntent.token(metadata, "bia")
          || ChatIntent.token(metadata, "ruou") || ChatIntent.token(metadata, "cocktail"));
      default -> true;
    };
  }

  private static String metadata(Dish dish) {
    return ChatIntent.normalize(dish.getName() + " " + dish.getDescription() + " " + dish.getCategoryName() + " " + dish.getDietaryLabel());
  }

  private static boolean matches(Dish dish, String taste) {
    if (List.of("chay", "vegetarian", "vegan").contains(taste)) {
      return ChatIntent.token(ChatIntent.normalize(java.util.Objects.toString(dish.getDietaryLabel(), "")), taste);
    }
    return ChatIntent.token(metadata(dish), taste);
  }

  private static Course course(Dish dish) {
    var category = ChatIntent.normalize(dish.getCategoryName());
    if (category.contains("khai vi")) return Course.STARTER;
    if (category.contains("trang mieng")) return Course.DESSERT;
    if (category.contains("do uong") || category.contains("thuc uong") || category.contains("nuoc uong")
        || ChatIntent.token(category, "ruou") || ChatIntent.token(category, "bia")) return Course.DRINK;
    return Course.MAIN;
  }

  private static List<Bundle> options(List<Dish> dishes, Course course, int portions) {
    var selected = sample(dishes.stream().sorted(Comparator.comparing(Dish::getPrice).thenComparing(Dish::getId)).toList(), 6);
    var variants = new ArrayList<Bundle>();
    for (Dish dish : selected) {
      if (portions <= PreorderForm.MAX_QUANTITY) variants.add(bundle(List.of(line(dish, course, portions))));
    }
    if (portions > 1) {
      for (int i = 0; i < selected.size(); i++) {
        for (int j = i + 1; j < selected.size(); j++) {
          variants.add(bundle(List.of(line(selected.get(i), course, (portions + 1) / 2),
              line(selected.get(j), course, portions / 2))));
        }
      }
    }
    return sample(variants.stream().sorted(BY_PRICE).toList(), COURSE_CHOICES);
  }

  private static <T> List<T> sample(List<T> values, int limit) {
    if (values.size() <= limit) return values;
    return java.util.stream.IntStream.range(0, limit)
        .mapToObj(index -> values.get(index * (values.size() - 1) / (limit - 1))).toList();
  }

  private static void combine(List<List<Bundle>> groups, int index, Bundle current, BigDecimal budget, List<Bundle> result) {
    if (index == groups.size()) {
      result.add(current);
      return;
    }
    combine(groups, index + 1, current, budget, result);
    for (Bundle option : groups.get(index)) {
      var cost = current.total().add(option.total());
      if (cost.compareTo(budget) > 0) continue;
      var lines = new ArrayList<>(current.lines());
      lines.addAll(option.lines());
      combine(groups, index + 1, new Bundle(lines, cost, current.courses() + 1), budget, result);
    }
  }

  private static Bundle bundle(List<Line> lines) {
    return new Bundle(lines, lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add), 1);
  }

  private static Line line(Dish dish, Course course, int quantity) {
    return new Line(dish.getId(), dish.getName(), dish.getImageUrl(), course.label, dish.getPrice(), quantity,
        dish.getPrice().multiply(BigDecimal.valueOf(quantity)));
  }

  private static Meal meal(String label, Bundle bundle, ChatIntent intent) {
    return new Meal(label, bundle.lines(), bundle.total(),
        bundle.total().divide(BigDecimal.valueOf(intent.guests()), 0, RoundingMode.HALF_UP),
        intent.budget() == null ? null : intent.budget().subtract(bundle.total()), bundle.courses() == Course.values().length);
  }
}
