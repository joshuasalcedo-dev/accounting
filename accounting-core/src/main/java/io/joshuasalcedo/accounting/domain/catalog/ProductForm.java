package io.joshuasalcedo.accounting.domain.catalog;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What form a product takes, which decides what happens when it is bought and sold:
 * <ul>
 *   <li>{@link Stocked}: goods kept in stock. Bought, they are an asset (inventory); sold, they leave stock at their
 *       cost, which becomes cost of goods sold.</li>
 *   <li>{@link Service}: work done. Nothing is stocked; what it costs to deliver is booked as it is incurred.</li>
 *   <li>{@link Digital}: a download, a licence, a subscription. Nothing is stocked, or only a count of licences.</li>
 *   <li>{@link Manufactured}: made from other products by a {@link Recipe}: built to stock (its own stock, costed from
 *       what went into it) or assembled when sold (its components leave stock then).</li>
 * </ul>
 */
public sealed interface ProductForm {

    /** True when the product itself is kept in stock, with a quantity and a cost. */
    boolean stocked();

    /**
     * Goods kept in stock.
     *
     * @param inventoryAccount the asset account its stock is kept on, e.g. "Inventory" or "Finished goods"
     */
    record Stocked(AccountId inventoryAccount) implements ProductForm {
        public Stocked {
            Objects.requireNonNull(inventoryAccount, "inventoryAccount");
        }

        @Override
        public boolean stocked() {
            return true;
        }
    }

    /** Work done for the customer. */
    record Service() implements ProductForm {
        @Override
        public boolean stocked() {
            return false;
        }
    }

    /**
     * Something digital.
     *
     * @param licences how many may be sold, when they are limited; null for unlimited
     */
    record Digital(Integer licences) implements ProductForm {
        public Digital {
            if (licences != null && licences < 0) {
                throw new IllegalArgumentException("Licences are 0 or more: " + licences);
            }
        }

        public static Digital unlimited() {
            return new Digital(null);
        }

        @Override
        public boolean stocked() {
            return false;
        }
    }

    /**
     * Made from other products by a recipe.
     *
     * @param assembly         when it is made
     * @param inventoryAccount where its stock is kept (finished goods), when it is built to stock; null when assembled
     *                         on sale
     * @param recipes          its recipes, each from the day it applies, so a change never rewrites what was made before
     */
    record Manufactured(Assembly assembly, AccountId inventoryAccount, List<Recipe> recipes) implements ProductForm {

        /** When a manufactured product is made. */
        public enum Assembly {
            /** In batches, ahead of sale: it has its own stock, costed from what went into it. */
            BUILT_TO_STOCK,
            /** When it is sold (a kit, a bundle, a meal): its components leave stock then; it has no stock of its own. */
            ASSEMBLED_ON_SALE
        }

        public Manufactured {
            Objects.requireNonNull(assembly, "assembly");
            if (assembly == Assembly.BUILT_TO_STOCK && inventoryAccount == null) {
                throw new IllegalArgumentException("A product built to stock needs the account its stock is kept on");
            }
            recipes = List.copyOf(Objects.requireNonNull(recipes, "recipes"));
            if (recipes.isEmpty()) {
                throw new IllegalArgumentException("A manufactured product needs a recipe");
            }
            if (recipes.stream().map(Recipe::from).distinct().count() != recipes.size()) {
                throw new IllegalArgumentException("Two recipes cannot start on the same day");
            }
        }

        @Override
        public boolean stocked() {
            return assembly == Assembly.BUILT_TO_STOCK;
        }

        /** The recipe in force on a day: the latest one that started on or before it. */
        public Optional<Recipe> recipeOn(LocalDate day) {
            return recipes.stream().filter(r -> !r.from().isAfter(day)).max(Comparator.comparing(Recipe::from));
        }

        /** The same product with a new recipe from its day on. */
        public Manufactured withRecipe(Recipe recipe) {
            return new Manufactured(assembly, inventoryAccount,
                                    java.util.stream.Stream.concat(recipes.stream(), java.util.stream.Stream.of(recipe)).toList());
        }
    }

    /**
     * What a manufactured product is made of, from a day on.
     *
     * @param from       the first day it applies
     * @param components what goes into one batch
     * @param yield      how many of the product one batch makes, e.g. 1, or 24 for a tray of buns
     */
    record Recipe(LocalDate from, List<Component> components, BigDecimal yield) {

        /** One component: how much of a product goes into one batch. */
        public record Component(ProductId product, BigDecimal quantity) {
            public Component {
                Objects.requireNonNull(product, "product");
                Objects.requireNonNull(quantity, "quantity");
                if (quantity.signum() <= 0) {
                    throw new IllegalArgumentException("A component's quantity must be positive: " + quantity);
                }
            }
        }

        public Recipe {
            Objects.requireNonNull(from, "from");
            components = List.copyOf(Objects.requireNonNull(components, "components"));
            if (components.isEmpty()) {
                throw new IllegalArgumentException("A recipe needs at least one component");
            }
            Objects.requireNonNull(yield, "yield");
            if (yield.signum() <= 0) {
                throw new IllegalArgumentException("A recipe's yield must be positive: " + yield);
            }
        }

        /** How much of each component one unit of the product takes. */
        public List<Component> perUnit() {
            return components.stream().map(c -> new Component(c.product(),
                    c.quantity().divide(yield, 6, java.math.RoundingMode.HALF_UP))).toList();
        }
    }
}
