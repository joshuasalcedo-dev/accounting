package io.joshuasalcedo.accounting.domain.core.money;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Fiat currency enumeration based on ISO 4217.
 *
 * <p>Contains all active ISO 4217 currency codes with their numeric code, display name, symbol, and
 * decimal places (minor unit).
 *
 * @see <a href="https://www.iso.org/iso-4217-currency-codes.html">ISO 4217</a>
 * @see <a href="https://www.iban.com/currency-codes">IBAN Currency Codes</a>
 * @author JoshuaSalcedo
 */
public enum FiatCurrency implements Currency {

  // ── Unknown / Default ───────────────────────────────────────────────────
  /** The null object, used when no currency is known. */
  UNKNOWN("XXX", 999, "Unknown Currency", "?", 0),

  // ── A ────────────────────────────────────────────────────────────────────
  /** د.إ, ISO 4217 code AED. */
  AED("AED", 784, "UAE Dirham", "د.إ", 2),
  /** ؋, ISO 4217 code AFN. */
  AFN("AFN", 971, "Afghani", "؋", 2),
  /** L, ISO 4217 code ALL. */
  ALL("ALL", 8, "Lek", "L", 2),
  /** ֏, ISO 4217 code AMD. */
  AMD("AMD", 51, "Armenian Dram", "֏", 2),
  /** ƒ, ISO 4217 code ANG. */
  ANG("ANG", 532, "Netherlands Antillean Guilder", "ƒ", 2),
  /** Kz, ISO 4217 code AOA. */
  AOA("AOA", 973, "Kwanza", "Kz", 2),
  /** $, ISO 4217 code ARS. */
  ARS("ARS", 32, "Argentine Peso", "$", 2),
  /** A$, ISO 4217 code AUD. */
  AUD("AUD", 36, "Australian Dollar", "A$", 2),
  /** ƒ, ISO 4217 code AWG. */
  AWG("AWG", 533, "Aruban Florin", "ƒ", 2),
  /** ₼, ISO 4217 code AZN. */
  AZN("AZN", 944, "Azerbaijanian Manat", "₼", 2),

  // ── B ────────────────────────────────────────────────────────────────────
  /** KM, ISO 4217 code BAM. */
  BAM("BAM", 977, "Convertible Mark", "KM", 2),
  /** Bds$, ISO 4217 code BBD. */
  BBD("BBD", 52, "Barbados Dollar", "Bds$", 2),
  /** ৳, ISO 4217 code BDT. */
  BDT("BDT", 50, "Taka", "৳", 2),
  /** лв, ISO 4217 code BGN. */
  BGN("BGN", 975, "Bulgarian Lev", "лв", 2),
  /** .د.ب, ISO 4217 code BHD. */
  BHD("BHD", 48, "Bahraini Dinar", ".د.ب", 3),
  /** FBu, ISO 4217 code BIF. */
  BIF("BIF", 108, "Burundi Franc", "FBu", 0),
  /** $, ISO 4217 code BMD. */
  BMD("BMD", 60, "Bermudian Dollar", "$", 2),
  /** B$, ISO 4217 code BND. */
  BND("BND", 96, "Brunei Dollar", "B$", 2),
  /** Bs., ISO 4217 code BOB. */
  BOB("BOB", 68, "Boliviano", "Bs.", 2),
  /** R$, ISO 4217 code BRL. */
  BRL("BRL", 986, "Brazilian Real", "R$", 2),
  /** B$, ISO 4217 code BSD. */
  BSD("BSD", 44, "Bahamian Dollar", "B$", 2),
  /** Nu., ISO 4217 code BTN. */
  BTN("BTN", 64, "Ngultrum", "Nu.", 2),
  /** P, ISO 4217 code BWP. */
  BWP("BWP", 72, "Pula", "P", 2),
  /** Br, ISO 4217 code BYN. */
  BYN("BYN", 933, "Belarussian Ruble", "Br", 2),
  /** BZ$, ISO 4217 code BZD. */
  BZD("BZD", 84, "Belize Dollar", "BZ$", 2),

  // ── C ────────────────────────────────────────────────────────────────────
  /** C$, ISO 4217 code CAD. */
  CAD("CAD", 124, "Canadian Dollar", "C$", 2),
  /** FC, ISO 4217 code CDF. */
  CDF("CDF", 976, "Congolese Franc", "FC", 2),
  /** CHF, ISO 4217 code CHF. */
  CHF("CHF", 756, "Swiss Franc", "CHF", 2),
  /** $, ISO 4217 code CLP. */
  CLP("CLP", 152, "Chilean Peso", "$", 0),
  /** ¥, ISO 4217 code CNY. */
  CNY("CNY", 156, "Chinese Yuan", "¥", 2),
  /** $, ISO 4217 code COP. */
  COP("COP", 170, "Colombian Peso", "$", 2),
  /** ₡, ISO 4217 code CRC. */
  CRC("CRC", 188, "Costa Rican Colon", "₡", 2),
  /** ₱, ISO 4217 code CUP. */
  CUP("CUP", 192, "Cuban Peso", "₱", 2),
  /** $, ISO 4217 code CVE. */
  CVE("CVE", 132, "Cabo Verde Escudo", "$", 2),
  /** Kč, ISO 4217 code CZK. */
  CZK("CZK", 203, "Czech Koruna", "Kč", 2),

  // ── D ────────────────────────────────────────────────────────────────────
  /** Fdj, ISO 4217 code DJF. */
  DJF("DJF", 262, "Djibouti Franc", "Fdj", 0),
  /** kr, ISO 4217 code DKK. */
  DKK("DKK", 208, "Danish Krone", "kr", 2),
  /** RD$, ISO 4217 code DOP. */
  DOP("DOP", 214, "Dominican Peso", "RD$", 2),
  /** د.ج, ISO 4217 code DZD. */
  DZD("DZD", 12, "Algerian Dinar", "د.ج", 2),

  // ── E ────────────────────────────────────────────────────────────────────
  /** E£, ISO 4217 code EGP. */
  EGP("EGP", 818, "Egyptian Pound", "E£", 2),
  /** Nfk, ISO 4217 code ERN. */
  ERN("ERN", 232, "Nakfa", "Nfk", 2),
  /** Br, ISO 4217 code ETB. */
  ETB("ETB", 230, "Ethiopian Birr", "Br", 2),
  /** €, ISO 4217 code EUR. */
  EUR("EUR", 978, "Euro", "€", 2),

  // ── F ────────────────────────────────────────────────────────────────────
  /** FJ$, ISO 4217 code FJD. */
  FJD("FJD", 242, "Fiji Dollar", "FJ$", 2),
  /** £, ISO 4217 code FKP. */
  FKP("FKP", 238, "Falkland Islands Pound", "£", 2),

  // ── G ────────────────────────────────────────────────────────────────────
  /** £, ISO 4217 code GBP. */
  GBP("GBP", 826, "Pound Sterling", "£", 2),
  /** ₾, ISO 4217 code GEL. */
  GEL("GEL", 981, "Lari", "₾", 2),
  /** GH₵, ISO 4217 code GHS. */
  GHS("GHS", 936, "Ghana Cedi", "GH₵", 2),
  /** £, ISO 4217 code GIP. */
  GIP("GIP", 292, "Gibraltar Pound", "£", 2),
  /** D, ISO 4217 code GMD. */
  GMD("GMD", 270, "Dalasi", "D", 2),
  /** FG, ISO 4217 code GNF. */
  GNF("GNF", 324, "Guinea Franc", "FG", 0),
  /** Q, ISO 4217 code GTQ. */
  GTQ("GTQ", 320, "Quetzal", "Q", 2),
  /** G$, ISO 4217 code GYD. */
  GYD("GYD", 328, "Guyana Dollar", "G$", 2),

  // ── H ────────────────────────────────────────────────────────────────────
  /** HK$, ISO 4217 code HKD. */
  HKD("HKD", 344, "Hong Kong Dollar", "HK$", 2),
  /** L, ISO 4217 code HNL. */
  HNL("HNL", 340, "Lempira", "L", 2),
  /** G, ISO 4217 code HTG. */
  HTG("HTG", 332, "Gourde", "G", 2),
  /** Ft, ISO 4217 code HUF. */
  HUF("HUF", 348, "Forint", "Ft", 2),

  // ── I ────────────────────────────────────────────────────────────────────
  /** Rp, ISO 4217 code IDR. */
  IDR("IDR", 360, "Rupiah", "Rp", 2),
  /** ₪, ISO 4217 code ILS. */
  ILS("ILS", 376, "New Israeli Sheqel", "₪", 2),
  /** ₹, ISO 4217 code INR. */
  INR("INR", 356, "Indian Rupee", "₹", 2),
  /** ع.د, ISO 4217 code IQD. */
  IQD("IQD", 368, "Iraqi Dinar", "ع.د", 3),
  /** ﷼, ISO 4217 code IRR. */
  IRR("IRR", 364, "Iranian Rial", "﷼", 2),
  /** kr, ISO 4217 code ISK. */
  ISK("ISK", 352, "Iceland Krona", "kr", 0),

  // ── J ────────────────────────────────────────────────────────────────────
  /** J$, ISO 4217 code JMD. */
  JMD("JMD", 388, "Jamaican Dollar", "J$", 2),
  /** د.ا, ISO 4217 code JOD. */
  JOD("JOD", 400, "Jordanian Dinar", "د.ا", 3),
  /** ¥, ISO 4217 code JPY. */
  JPY("JPY", 392, "Japanese Yen", "¥", 0),

  // ── K ────────────────────────────────────────────────────────────────────
  /** KSh, ISO 4217 code KES. */
  KES("KES", 404, "Kenyan Shilling", "KSh", 2),
  /** лв, ISO 4217 code KGS. */
  KGS("KGS", 417, "Som", "лв", 2),
  /** ៛, ISO 4217 code KHR. */
  KHR("KHR", 116, "Riel", "៛", 2),
  /** CF, ISO 4217 code KMF. */
  KMF("KMF", 174, "Comoro Franc", "CF", 0),
  /** ₩, ISO 4217 code KPW. */
  KPW("KPW", 408, "North Korean Won", "₩", 2),
  /** ₩, ISO 4217 code KRW. */
  KRW("KRW", 410, "South Korean Won", "₩", 0),
  /** د.ك, ISO 4217 code KWD. */
  KWD("KWD", 414, "Kuwaiti Dinar", "د.ك", 3),
  /** CI$, ISO 4217 code KYD. */
  KYD("KYD", 136, "Cayman Islands Dollar", "CI$", 2),
  /** ₸, ISO 4217 code KZT. */
  KZT("KZT", 398, "Tenge", "₸", 2),

  // ── L ────────────────────────────────────────────────────────────────────
  /** ₭, ISO 4217 code LAK. */
  LAK("LAK", 418, "Kip", "₭", 2),
  /** L£, ISO 4217 code LBP. */
  LBP("LBP", 422, "Lebanese Pound", "L£", 2),
  /** Rs, ISO 4217 code LKR. */
  LKR("LKR", 144, "Sri Lanka Rupee", "Rs", 2),
  /** L$, ISO 4217 code LRD. */
  LRD("LRD", 430, "Liberian Dollar", "L$", 2),
  /** M, ISO 4217 code LSL. */
  LSL("LSL", 426, "Loti", "M", 2),
  /** ل.د, ISO 4217 code LYD. */
  LYD("LYD", 434, "Libyan Dinar", "ل.د", 3),

  // ── M ────────────────────────────────────────────────────────────────────
  /** MAD, ISO 4217 code MAD. */
  MAD("MAD", 504, "Moroccan Dirham", "MAD", 2),
  /** L, ISO 4217 code MDL. */
  MDL("MDL", 498, "Moldovan Leu", "L", 2),
  /** Ar, ISO 4217 code MGA. */
  MGA("MGA", 969, "Malagasy Ariary", "Ar", 2),
  /** ден, ISO 4217 code MKD. */
  MKD("MKD", 807, "Denar", "ден", 2),
  /** K, ISO 4217 code MMK. */
  MMK("MMK", 104, "Kyat", "K", 2),
  /** ₮, ISO 4217 code MNT. */
  MNT("MNT", 496, "Tugrik", "₮", 2),
  /** MOP$, ISO 4217 code MOP. */
  MOP("MOP", 446, "Pataca", "MOP$", 2),
  /** UM, ISO 4217 code MRU. */
  MRU("MRU", 929, "Ouguiya", "UM", 2),
  /** ₨, ISO 4217 code MUR. */
  MUR("MUR", 480, "Mauritius Rupee", "₨", 2),
  /** Rf, ISO 4217 code MVR. */
  MVR("MVR", 462, "Rufiyaa", "Rf", 2),
  /** MK, ISO 4217 code MWK. */
  MWK("MWK", 454, "Kwacha", "MK", 2),
  /** MX$, ISO 4217 code MXN. */
  MXN("MXN", 484, "Mexican Peso", "MX$", 2),
  /** RM, ISO 4217 code MYR. */
  MYR("MYR", 458, "Malaysian Ringgit", "RM", 2),
  /** MT, ISO 4217 code MZN. */
  MZN("MZN", 943, "Mozambique Metical", "MT", 2),

  // ── N ────────────────────────────────────────────────────────────────────
  /** N$, ISO 4217 code NAD. */
  NAD("NAD", 516, "Namibia Dollar", "N$", 2),
  /** ₦, ISO 4217 code NGN. */
  NGN("NGN", 566, "Naira", "₦", 2),
  /** C$, ISO 4217 code NIO. */
  NIO("NIO", 558, "Cordoba Oro", "C$", 2),
  /** kr, ISO 4217 code NOK. */
  NOK("NOK", 578, "Norwegian Krone", "kr", 2),
  /** ₨, ISO 4217 code NPR. */
  NPR("NPR", 524, "Nepalese Rupee", "₨", 2),
  /** NZ$, ISO 4217 code NZD. */
  NZD("NZD", 554, "New Zealand Dollar", "NZ$", 2),

  // ── O ────────────────────────────────────────────────────────────────────
  /** ر.ع., ISO 4217 code OMR. */
  OMR("OMR", 512, "Rial Omani", "ر.ع.", 3),

  // ── P ────────────────────────────────────────────────────────────────────
  /** B/., ISO 4217 code PAB. */
  PAB("PAB", 590, "Balboa", "B/.", 2),
  /** S/., ISO 4217 code PEN. */
  PEN("PEN", 604, "Nuevo Sol", "S/.", 2),
  /** K, ISO 4217 code PGK. */
  PGK("PGK", 598, "Kina", "K", 2),
  /** ₱, ISO 4217 code PHP. */
  PHP("PHP", 608, "Philippine Peso", "₱", 2),
  /** ₨, ISO 4217 code PKR. */
  PKR("PKR", 586, "Pakistan Rupee", "₨", 2),
  /** zł, ISO 4217 code PLN. */
  PLN("PLN", 985, "Zloty", "zł", 2),
  /** ₲, ISO 4217 code PYG. */
  PYG("PYG", 600, "Guarani", "₲", 0),

  // ── Q ────────────────────────────────────────────────────────────────────
  /** ر.ق, ISO 4217 code QAR. */
  QAR("QAR", 634, "Qatari Rial", "ر.ق", 2),

  // ── R ────────────────────────────────────────────────────────────────────
  /** lei, ISO 4217 code RON. */
  RON("RON", 946, "Romanian Leu", "lei", 2),
  /** дин., ISO 4217 code RSD. */
  RSD("RSD", 941, "Serbian Dinar", "дин.", 2),
  /** ₽, ISO 4217 code RUB. */
  RUB("RUB", 643, "Russian Ruble", "₽", 2),
  /** RF, ISO 4217 code RWF. */
  RWF("RWF", 646, "Rwanda Franc", "RF", 0),

  // ── S ────────────────────────────────────────────────────────────────────
  /** ر.س, ISO 4217 code SAR. */
  SAR("SAR", 682, "Saudi Riyal", "ر.س", 2),
  /** SI$, ISO 4217 code SBD. */
  SBD("SBD", 90, "Solomon Islands Dollar", "SI$", 2),
  /** ₨, ISO 4217 code SCR. */
  SCR("SCR", 690, "Seychelles Rupee", "₨", 2),
  /** ج.س., ISO 4217 code SDG. */
  SDG("SDG", 938, "Sudanese Pound", "ج.س.", 2),
  /** kr, ISO 4217 code SEK. */
  SEK("SEK", 752, "Swedish Krona", "kr", 2),
  /** S$, ISO 4217 code SGD. */
  SGD("SGD", 702, "Singapore Dollar", "S$", 2),
  /** £, ISO 4217 code SHP. */
  SHP("SHP", 654, "Saint Helena Pound", "£", 2),
  /** Le, ISO 4217 code SLE. */
  SLE("SLE", 925, "Leone", "Le", 2),
  /** Sh, ISO 4217 code SOS. */
  SOS("SOS", 706, "Somali Shilling", "Sh", 2),
  /** $, ISO 4217 code SRD. */
  SRD("SRD", 968, "Surinam Dollar", "$", 2),
  /** £, ISO 4217 code SSP. */
  SSP("SSP", 728, "South Sudanese Pound", "£", 2),
  /** Db, ISO 4217 code STN. */
  STN("STN", 930, "Dobra", "Db", 2),
  /** ₡, ISO 4217 code SVC. */
  SVC("SVC", 222, "El Salvador Colon", "₡", 2),
  /** £S, ISO 4217 code SYP. */
  SYP("SYP", 760, "Syrian Pound", "£S", 2),
  /** E, ISO 4217 code SZL. */
  SZL("SZL", 748, "Lilangeni", "E", 2),

  // ── T ────────────────────────────────────────────────────────────────────
  /** ฿, ISO 4217 code THB. */
  THB("THB", 764, "Baht", "฿", 2),
  /** SM, ISO 4217 code TJS. */
  TJS("TJS", 972, "Somoni", "SM", 2),
  /** T, ISO 4217 code TMT. */
  TMT("TMT", 934, "Turkmenistan New Manat", "T", 2),
  /** د.ت, ISO 4217 code TND. */
  TND("TND", 788, "Tunisian Dinar", "د.ت", 3),
  /** T$, ISO 4217 code TOP. */
  TOP("TOP", 776, "Pa'anga", "T$", 2),
  /** ₺, ISO 4217 code TRY. */
  TRY("TRY", 949, "Turkish Lira", "₺", 2),
  /** TT$, ISO 4217 code TTD. */
  TTD("TTD", 780, "Trinidad and Tobago Dollar", "TT$", 2),
  /** NT$, ISO 4217 code TWD. */
  TWD("TWD", 901, "New Taiwan Dollar", "NT$", 2),
  /** TSh, ISO 4217 code TZS. */
  TZS("TZS", 834, "Tanzanian Shilling", "TSh", 2),

  // ── U ────────────────────────────────────────────────────────────────────
  /** ₴, ISO 4217 code UAH. */
  UAH("UAH", 980, "Hryvnia", "₴", 2),
  /** USh, ISO 4217 code UGX. */
  UGX("UGX", 800, "Uganda Shilling", "USh", 0),
  /** $, ISO 4217 code USD. */
  USD("USD", 840, "US Dollar", "$", 2),
  /** $U, ISO 4217 code UYU. */
  UYU("UYU", 858, "Peso Uruguayo", "$U", 2),
  /** сўм, ISO 4217 code UZS. */
  UZS("UZS", 860, "Uzbekistan Sum", "сўм", 2),

  // ── V ────────────────────────────────────────────────────────────────────
  /** Bs.D, ISO 4217 code VED. */
  VED("VED", 926, "Bolivar Digital", "Bs.D", 2),
  /** Bs.S, ISO 4217 code VES. */
  VES("VES", 928, "Bolivar Soberano", "Bs.S", 2),
  /** ₫, ISO 4217 code VND. */
  VND("VND", 704, "Dong", "₫", 0),
  /** VT, ISO 4217 code VUV. */
  VUV("VUV", 548, "Vatu", "VT", 0),

  // ── W ────────────────────────────────────────────────────────────────────
  /** WS$, ISO 4217 code WST. */
  WST("WST", 882, "Tala", "WS$", 2),

  // ── X (Regional / Supranational) ────────────────────────────────────────
  /** FCFA, ISO 4217 code XAF. */
  XAF("XAF", 950, "CFA Franc BEAC", "FCFA", 0),
  /** EC$, ISO 4217 code XCD. */
  XCD("XCD", 951, "East Caribbean Dollar", "EC$", 2),
  /** CFA, ISO 4217 code XOF. */
  XOF("XOF", 952, "CFA Franc BCEAO", "CFA", 0),
  /** ₣, ISO 4217 code XPF. */
  XPF("XPF", 953, "CFP Franc", "₣", 0),

  // ── Y ────────────────────────────────────────────────────────────────────
  /** ﷼, ISO 4217 code YER. */
  YER("YER", 886, "Yemeni Rial", "﷼", 2),

  // ── Z ────────────────────────────────────────────────────────────────────
  /** R, ISO 4217 code ZAR. */
  ZAR("ZAR", 710, "South African Rand", "R", 2),
  /** ZK, ISO 4217 code ZMW. */
  ZMW("ZMW", 967, "Zambian Kwacha", "ZK", 2),
  /** Z$, ISO 4217 code ZWL. */
  ZWL("ZWL", 932, "Zimbabwe Dollar", "Z$", 2);

  // ── Fields ──────────────────────────────────────────────────────────────

  private final String code;
  private final int numericCode;
  private final String displayName;
  private final String symbol;
  private final int decimalPlaces;

  // ── Lookup caches ───────────────────────────────────────────────────────

  private static final Map<String, FiatCurrency> BY_CODE =
      Arrays.stream(values())
          .collect(Collectors.toUnmodifiableMap(FiatCurrency::code, Function.identity()));

  private static final Map<Integer, FiatCurrency> BY_NUMERIC =
      Arrays.stream(values())
          .collect(
              Collectors.toUnmodifiableMap(
                  FiatCurrency::numericCode,
                  Function.identity(),
                  (a, b) -> a // first wins on duplicate numeric codes
                  ));

  // ── Constructor ─────────────────────────────────────────────────────────

  FiatCurrency(String code, int numericCode, String displayName, String symbol, int decimalPlaces) {
    this.code = code;
    this.numericCode = numericCode;
    this.displayName = displayName;
    this.symbol = symbol;
    this.decimalPlaces = decimalPlaces;
  }

  // ── Currency interface ───────────────────────────────────────────────────

  @Override
  public String code() {
    return code;
  }

  @Override
  public String displayName() {
    return displayName;
  }

  @Override
  public String symbol() {
    return symbol;
  }

  @Override
  public int decimalPlaces() {
    return decimalPlaces;
  }

  /** Returns the ISO 4217 numeric code. */
  public int numericCode() {
    return numericCode;
  }

  // ── Queries ─────────────────────────────────────────────────────────────

  /** Whether this is the unknown/placeholder currency. */
  public boolean isUnknown() {
    return this == UNKNOWN;
  }

  /** Whether this currency has minor units (decimal places > 0). */
  public boolean hasMinorUnit() {
    return decimalPlaces > 0;
  }

  /** Whether this is a 3-decimal dinar-type currency (BHD, IQD, JOD, KWD, LYD, OMR, TND). */
  public boolean isThreeDecimal() {
    return decimalPlaces == 3;
  }

  /** Whether this is a zero-decimal currency (JPY, KRW, etc.). */
  public boolean isZeroDecimal() {
    return decimalPlaces == 0 && this != UNKNOWN;
  }

  // ── Lookup Methods ──────────────────────────────────────────────────────

  /**
   * Looks up a currency by its ISO 4217 alpha code (case-insensitive).
   *
   * @param code the 3-letter code, e.g. "USD", "eur"
   * @return the matching FiatCurrency
   */
  public static FiatCurrency fromCode(String code) {
    if (code == null || code.isBlank()) return UNKNOWN;
    FiatCurrency result = BY_CODE.get(code.strip().toUpperCase(Locale.ROOT));
    return result != null ? result : UNKNOWN;
  }

  /**
   * Looks up a currency by its ISO 4217 numeric code.
   *
   * @param numericCode the numeric code, e.g. 840 for USD
   * @return the matching FiatCurrency
   */
  public static FiatCurrency fromNumericCode(int numericCode) {
    FiatCurrency result = BY_NUMERIC.get(numericCode);
    return result != null ? result : UNKNOWN;
  }

  /**
   * Looks up a currency by code, returning Optional.
   *
   * @param code the 3-letter code
   * @return Optional containing the currency, or empty if not found
   */
  public static Optional<FiatCurrency> findByCode(String code) {
    if (code == null || code.isBlank()) return Optional.empty();
    FiatCurrency result = BY_CODE.get(code.strip().toUpperCase(Locale.ROOT));
    return result != null && result != UNKNOWN ? Optional.of(result) : Optional.empty();
  }

  /**
   * Checks if a given code is a valid ISO 4217 currency code.
   *
   * @param code the code to check
   * @return true if valid
   */
  public static boolean isValidCode(String code) {
    if (code == null || code.isBlank()) return false;
    FiatCurrency result = BY_CODE.get(code.strip().toUpperCase(Locale.ROOT));
    return result != null && result != UNKNOWN;
  }

  /** Returns the default currency (UNKNOWN). */
  public static FiatCurrency defaultCurrency() {
    return UNKNOWN;
  }

  @Override
  public String toString() {
    return "%s (%s)".formatted(code, displayName);
  }
}
