/*!
 * RankQuest Wiki — Bảng giá cửa hàng (tiếng Việt)
 * Có ô tìm kiếm, lọc danh mục và sắp xếp giá mua / giá bán / tên.
 *
 * Cách dùng trong shop.html:
 *   <div id="bang-gia" data-src="shop.json"></div>
 *   <script src="shop-prices.js" defer></script>
 */
(function () {
  'use strict';

  /* ---------- Tên tiếng Việt (thêm vào thoải mái) ---------- */
  var VI = {
    diamond: 'Kim cương', emerald: 'Ngọc lục bảo', gold_ingot: 'Thỏi vàng',
    iron_ingot: 'Thỏi sắt', copper_ingot: 'Thỏi đồng', netherite_ingot: 'Thỏi netherite',
    netherite_scrap: 'Mảnh netherite', coal: 'Than đá', charcoal: 'Than củi',
    redstone: 'Bột đá đỏ', lapis_lazuli: 'Ngọc lưu ly', quartz: 'Thạch anh',
    amethyst_shard: 'Mảnh thạch anh tím', raw_iron: 'Sắt thô', raw_gold: 'Vàng thô',
    raw_copper: 'Đồng thô', diamond_ore: 'Quặng kim cương', iron_ore: 'Quặng sắt',
    gold_ore: 'Quặng vàng', coal_ore: 'Quặng than', emerald_ore: 'Quặng ngọc lục bảo',
    ancient_debris: 'Mảnh vỡ cổ đại', obsidian: 'Hắc diện thạch', cobblestone: 'Đá cuội',
    stone: 'Đá', dirt: 'Đất', sand: 'Cát', gravel: 'Sỏi', glass: 'Kính', netherrack: 'Đá địa ngục',
    oak_log: 'Gỗ sồi', spruce_log: 'Gỗ vân sam', birch_log: 'Gỗ bạch dương',
    jungle_log: 'Gỗ rừng nhiệt đới', acacia_log: 'Gỗ keo', dark_oak_log: 'Gỗ sồi đen',
    cherry_log: 'Gỗ anh đào', mangrove_log: 'Gỗ đước', bamboo: 'Tre', stick: 'Que gỗ',
    wheat: 'Lúa mì', wheat_seeds: 'Hạt lúa mì', carrot: 'Cà rốt', potato: 'Khoai tây',
    beetroot: 'Củ dền', pumpkin: 'Bí ngô', melon_slice: 'Lát dưa hấu', melon: 'Dưa hấu',
    sugar_cane: 'Mía', sugar: 'Đường', apple: 'Táo', golden_apple: 'Táo vàng',
    enchanted_golden_apple: 'Táo vàng phù phép', bread: 'Bánh mì', cake: 'Bánh kem',
    cookie: 'Bánh quy', cooked_beef: 'Bò nướng', beef: 'Thịt bò sống', cooked_porkchop: 'Heo nướng',
    porkchop: 'Thịt heo sống', cooked_chicken: 'Gà nướng', chicken: 'Thịt gà sống',
    cooked_mutton: 'Cừu nướng', mutton: 'Thịt cừu sống', cooked_cod: 'Cá tuyết nướng',
    cod: 'Cá tuyết', cooked_salmon: 'Cá hồi nướng', salmon: 'Cá hồi', egg: 'Trứng',
    milk_bucket: 'Xô sữa', bone: 'Xương', bone_meal: 'Bột xương', string: 'Sợi chỉ',
    feather: 'Lông vũ', leather: 'Da', gunpowder: 'Thuốc súng', slime_ball: 'Cục nhầy',
    ender_pearl: 'Ngọc ender', ender_eye: 'Mắt ender', blaze_rod: 'Gậy blaze',
    blaze_powder: 'Bột blaze', ghast_tear: 'Nước mắt ghast', nether_star: 'Sao địa ngục',
    nether_wart: 'U địa ngục', shulker_shell: 'Vỏ shulker', totem_of_undying: 'Vật tổ bất tử',
    elytra: 'Cánh elytra', trident: 'Đinh ba', experience_bottle: 'Chai kinh nghiệm',
    name_tag: 'Thẻ tên', saddle: 'Yên ngựa', lead: 'Dây dắt', book: 'Sách',
    enchanted_book: 'Sách phù phép', paper: 'Giấy', arrow: 'Mũi tên', bow: 'Cung',
    crossbow: 'Nỏ', shield: 'Khiên', fishing_rod: 'Cần câu', torch: 'Đuốc',
    ladder: 'Thang', chest: 'Rương', ender_chest: 'Rương ender', shulker_box: 'Hộp shulker',
    anvil: 'Đe', beacon: 'Đèn hiệu', tnt: 'TNT', water_bucket: 'Xô nước',
    lava_bucket: 'Xô dung nham', bucket: 'Xô', ice: 'Băng', snowball: 'Cầu tuyết',
    diamond_sword: 'Kiếm kim cương', diamond_pickaxe: 'Cúp kim cương',
    diamond_axe: 'Rìu kim cương', diamond_shovel: 'Xẻng kim cương',
    diamond_helmet: 'Mũ kim cương', diamond_chestplate: 'Giáp ngực kim cương',
    diamond_leggings: 'Quần kim cương', diamond_boots: 'Giày kim cương',
    netherite_sword: 'Kiếm netherite', netherite_pickaxe: 'Cúp netherite',
    iron_sword: 'Kiếm sắt', iron_pickaxe: 'Cúp sắt', rank_ticket: 'Vé rank', vip_ticket: 'Vé VIP',
    flint_and_steel: 'Bật lửa', carrot_on_a_stick: 'Cần câu cà rốt',
    warped_fungus_on_a_stick: 'Cần câu nấm Warped', powder_snow_bucket: 'Xô tuyết bột',
    cooked_rabbit: 'Thịt thỏ nấu chín', rabbit: 'Thịt thỏ sống', clay_ball: 'Cục đất sét',
    spider_eye: 'Mắt nhện', fermented_spider_eye: 'Mắt nhện lên men', ink_sac: 'Túi mực',
    glow_ink_sac: 'Túi mực phát sáng', heart_of_the_sea: 'Trái tim của biển',
    nautilus_shell: 'Vỏ ốc anh vũ', dragon_egg: 'Trứng rồng', dragon_breath: 'Hơi thở rồng',
    popped_chorus_fruit: 'Quả chorus nổ', disc_fragment_5: 'Mảnh đĩa nhạc 5',
    phantom_membrane: 'Màng phantom', turtle_helmet: 'Mũ rùa', armadillo_scute: 'Vảy tatu',
    wolf_armor: 'Giáp sói', breeze_rod: 'Gậy breeze', wind_charge: 'Cầu gió',
    sea_pickle: 'Dưa chuột biển', lily_pad: 'Lá sen', dead_bush: 'Bụi cây khô',
    hanging_roots: 'Rễ treo', pink_petals: 'Cánh hoa hồng', mangrove_propagule: 'Mầm đước',
    rabbit_foot: 'Chân thỏ', glistering_melon_slice: 'Lát dưa hấu lấp lánh',
    wither_skeleton_skull: 'Đầu lâu wither skeleton', red_nether_bricks: 'Gạch Nether đỏ',
    nether_gold_ore: 'Quặng vàng Nether', crimson_nylium: 'Nylium Crimson', warped_nylium: 'Nylium Warped',
    nether_sprouts: 'Mầm Nether', pitcher_pod: 'Hạt cây bình', bee_nest: 'Tổ ong dại',
    magma_cream: 'Kem magma', echo_shard: 'Mảnh vọng âm', prismarine_crystals: 'Tinh thể prismarine',
    end_rod: 'Gậy End', crafter: 'Máy chế tạo', activator_rail: 'Đường ray kích hoạt',
    spyglass: 'Ống nhòm', recovery_compass: 'La bàn phục hồi', axolotl_bucket: 'Xô axolotl',
    sniffer_egg: 'Trứng sniffer', ominous_bottle: 'Chai điềm gở', trial_key: 'Chìa thử thách', heavy_core: 'Lõi nặng'
  };

  /* ---------- Tiện ích ---------- */
  var BUY_KEYS = ['buy', 'buyPrice', 'buy_price', 'price', 'cost'];
  var SELL_KEYS = ['sell', 'sellPrice', 'sell_price', 'sellValue', 'sell_value'];
  var ID_KEYS = ['item', 'itemId', 'item_id', 'registry', 'registryId', 'id'];
  var CAT_KEYS = ['category', 'cat', 'group', 'type', 'danhMuc'];
  var NAME_KEYS = ['name_vi', 'nameVi', 'vi', 'name', 'displayName', 'label'];

  function pick(o, keys) {
    if (!o || typeof o !== 'object') return undefined;
    for (var i = 0; i < keys.length; i++) {
      var v = o[keys[i]];
      if (v !== undefined && v !== null) return v;
    }
    return undefined;
  }
  function num(v) {
    if (typeof v === 'number' && isFinite(v)) return v;
    if (typeof v === 'string' && v.trim() !== '') {
      var n = parseFloat(v.replace(',', '.'));
      return isNaN(n) ? null : n;
    }
    return null;
  }
  function str(v) { return typeof v === 'string' ? v : ''; }
  function strip(s) {
    return String(s).toLowerCase().normalize('NFD')
      .replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd');
  }
  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function shortId(id) { return String(id).replace(/^[a-z0-9_.-]+:/i, ''); }
  function pretty(id) {
    var s = shortId(id).replace(/_/g, ' ');
    return s.charAt(0).toUpperCase() + s.slice(1);
  }

  /* ---------- Dịch tên tự động từ id (ghép từ) ---------- */
  var TT = {};
  function addT(kind, obj) { for (var k in obj) TT[k] = [obj[k], kind]; }
  // n = danh từ (đảo thứ tự: "fence gate" -> "Cổng hàng rào"), m = vật liệu/màu (đứng sau),
  // w = loại gỗ, s = trạng thái (đứng cuối), còn lại giữ nguyên tiếng Anh
  addT('n', {
    'stairs': 'cầu thang', 'slab': 'bậc', 'fence': 'hàng rào', 'fence gate': 'cổng hàng rào',
    'door': 'cửa', 'trapdoor': 'cửa sập', 'button': 'nút bấm', 'pressure plate': 'bàn đạp áp lực',
    'sign': 'biển', 'hanging sign': 'biển treo', 'planks': 'ván gỗ', 'log': 'khúc gỗ',
    'wood': 'thân gỗ', 'stem': 'thân', 'hyphae': 'thân đặc', 'block': 'khối', 'blocks': 'khối',
    'wall': 'tường', 'brick': 'gạch', 'bricks': 'gạch', 'tiles': 'gạch lát', 'tile': 'gạch lát',
    'pane': 'tấm', 'glass': 'kính', 'stained glass': 'kính màu', 'terracotta': 'đất nung',
    'glazed terracotta': 'gạch men', 'concrete': 'bê tông', 'concrete powder': 'bột bê tông',
    'wool': 'len', 'carpet': 'thảm', 'bed': 'giường', 'candle': 'nến', 'banner': 'biểu ngữ',
    'banner pattern': 'mẫu biểu ngữ', 'shulker box': 'hộp shulker', 'stone': 'đá',
    'cobblestone': 'đá cuội', 'sandstone': 'đá cát', 'red sandstone': 'đá cát đỏ',
    'deepslate': 'đá phiến sâu', 'blackstone': 'đá đen', 'tuff': 'đá tuff', 'mud': 'bùn',
    'prismarine': 'prismarine', 'quartz': 'thạch anh', 'purpur': 'purpur', 'basalt': 'bazan',
    'andesite': 'andesit', 'diorite': 'diorit', 'granite': 'granit', 'calcite': 'canxit',
    'dripstone': 'thạch nhũ', 'sponge': 'bọt biển', 'ice': 'băng', 'snow': 'tuyết',
    'coral': 'san hô', 'coral fan': 'quạt san hô', 'coral block': 'khối san hô', 'fan': 'quạt',
    'leaves': 'lá', 'sapling': 'cây non', 'flower': 'hoa', 'seeds': 'hạt giống', 'fungus': 'nấm',
    'roots': 'rễ', 'mushroom': 'nấm', 'moss': 'rêu', 'carpet moss': 'thảm rêu', 'vine': 'dây leo',
    'ore': 'quặng', 'ingot': 'thỏi', 'nugget': 'mảnh', 'raw': 'thô', 'shard': 'mảnh',
    'pickaxe': 'cúp', 'axe': 'rìu', 'shovel': 'xẻng', 'hoe': 'cuốc', 'sword': 'kiếm',
    'helmet': 'mũ', 'chestplate': 'giáp ngực', 'leggings': 'quần giáp', 'boots': 'giày',
    'horse armor': 'giáp ngựa', 'armor': 'giáp', 'bucket': 'xô', 'boat': 'thuyền',
    'chest': 'rương', 'furnace': 'lò nung', 'table': 'bàn', 'stand': 'giá', 'frame': 'khung',
    'bars': 'chấn song', 'chain': 'xích', 'lantern': 'đèn lồng', 'torch': 'đuốc', 'lamp': 'đèn',
    'rail': 'đường ray', 'minecart': 'xe mỏ', 'pot': 'chậu', 'head': 'đầu', 'skull': 'đầu lâu',
    'music disc': 'đĩa nhạc', 'smithing template': 'mẫu rèn', 'armor trim smithing template': 'mẫu rèn viền giáp',
    'upgrade smithing template': 'mẫu rèn nâng cấp', 'horn': 'tù và', 'goat horn': 'tù và dê',
    'bulb': 'bóng đèn', 'copper bulb': 'bóng đèn đồng', 'grate': 'lưới', 'chiseled': 'chạm khắc',
    'pillar': 'cột', 'bookshelf': 'giá sách', 'egg': 'trứng', 'berries': 'quả mọng', 'stew': 'súp',
    'soup': 'súp', 'pie': 'bánh nướng', 'bowl': 'bát', 'bottle': 'chai', 'dust': 'bụi',
    'powder': 'bột', 'eye': 'mắt', 'heart': 'trái tim', 'shell': 'vỏ', 'scute': 'vảy rùa',
    'fruit': 'quả', 'flesh': 'thịt', 'membrane': 'màng', 'hide': 'da', 'sac': 'túi', 'ink sac': 'túi mực',
    'plant': 'cây', 'pad': 'lá', 'nest': 'tổ', 'beehive': 'tổ ong', 'honeycomb': 'tổ ong', 'cactus': 'xương rồng',
    'anvil': 'đe', 'hopper': 'phễu', 'piston': 'pít-tông', 'tnt': 'TNT', 'compass': 'la bàn',
    'campfire': 'lửa trại', 'brush': 'chổi', 'shears': 'kéo', 'clock': 'đồng hồ', 'stick': 'que'
  });
  addT('m', {
    'white': 'trắng', 'orange': 'cam', 'magenta': 'hồng tím', 'light blue': 'xanh dương nhạt',
    'yellow': 'vàng', 'lime': 'xanh lá nhạt', 'pink': 'hồng', 'gray': 'xám', 'light gray': 'xám nhạt',
    'cyan': 'lục lam', 'purple': 'tím', 'blue': 'xanh dương', 'brown': 'nâu', 'green': 'xanh lá',
    'red': 'đỏ', 'black': 'đen', 'iron': 'sắt', 'gold': 'vàng', 'golden': 'vàng', 'diamond': 'kim cương',
    'netherite': 'netherite', 'copper': 'đồng', 'leather': 'da', 'emerald': 'ngọc lục bảo',
    'lapis': 'lưu ly', 'redstone': 'đá đỏ', 'coal': 'than', 'wooden': 'gỗ', 'stone': 'đá',
    'nether': 'Nether', 'end': 'End', 'soul': 'linh hồn', 'sea': 'biển', 'glow': 'phát sáng',
    'dark': 'tối', 'light': 'sáng', 'big': 'lớn', 'small': 'nhỏ', 'large': 'lớn', 'tall': 'cao',
    'short': 'ngắn', 'wild': 'hoang dã', 'sweet': 'ngọt', 'honey': 'mật ong', 'turtle': 'rùa',
    'spider': 'nhện', 'creeper': 'creeper', 'skeleton': 'bộ xương', 'wither': 'wither',
    'piglin': 'piglin', 'dragon': 'rồng', 'rabbit': 'thỏ', 'phantom': 'phantom', 'chorus': 'chorus',
    'amethyst': 'thạch anh tím', 'flowering': 'ra hoa', 'dead': 'chết', 'rooted': 'có rễ',
    'tinted': 'nhuộm', 'powered': 'có điện', 'detector': 'cảm biến', 'sticky': 'dính',
    'trapped': 'bẫy', 'crying': 'khóc', 'jack': 'jack', 'o': 'o', 'lantern': 'lồng', 'daylight': 'ánh sáng ngày'
  });
  addT('w', {
    'oak': 'sồi', 'spruce': 'vân sam', 'birch': 'bạch dương', 'jungle': 'rừng nhiệt đới',
    'acacia': 'keo', 'dark oak': 'sồi đen', 'mangrove': 'đước', 'cherry': 'anh đào',
    'bamboo': 'tre', 'crimson': 'Crimson', 'warped': 'Warped', 'pale oak': 'sồi nhợt'
  });
  addT('s', {
    'stripped': 'đã bóc vỏ', 'polished': 'đánh bóng', 'smooth': 'nhẵn', 'cracked': 'nứt',
    'mossy': 'phủ rêu', 'cut': 'cắt', 'chiseled': 'chạm khắc', 'cobbled': 'cuội', 'dried': 'khô',
    'baked': 'nướng', 'cooked': 'nấu chín', 'glazed': 'tráng men', 'exposed': 'hơi gỉ',
    'weathered': 'gỉ vừa', 'oxidized': 'gỉ nặng', 'waxed': 'tráng sáp', 'packed': 'nén',
    'coarse': 'thô', 'wet': 'ướt', 'chipped': 'sứt', 'damaged': 'hư hại', 'gilded': 'mạ vàng',
    'cut copper': 'đồng cắt', 'cracked': 'nứt', 'rotten': 'thối', 'poisonous': 'độc', 'glistering': 'lấp lánh',
    'suspicious': 'khả nghi', 'fermented': 'lên men', 'enchanted': 'phù phép', 'pointed': 'nhọn'
  });

  addT('n', {
    'dirt': 'đất', 'sand': 'cát', 'red sand': 'cát đỏ', 'gravel': 'sỏi', 'soul sand': 'cát linh hồn',
    'soul soil': 'đất linh hồn', 'grass block': 'khối cỏ', 'grass': 'cỏ', 'clay': 'đất sét',
    'podzol': 'đất podzol', 'mycelium': 'sợi nấm', 'obsidian': 'hắc diện thạch', 'netherrack': 'đá địa ngục',
    'glowstone': 'đá phát sáng', 'shroomlight': 'đèn nấm', 'jack o lantern': 'bí ngô khắc mặt',
    'end stone': 'đá End', 'cobbled deepslate': 'đá phiến sâu cuội', 'bamboo mosaic': 'ván tre ghép',
    'wart': 'u', 'magma block': 'khối magma', 'note block': 'khối nhạc', 'turtle scute': 'vảy rùa',
    'kelp': 'tảo bẹ', 'dried kelp': 'tảo bẹ khô', 'fern': 'dương xỉ', 'lichen': 'địa y', 'tulip': 'hoa tulip',
    'dandelion': 'hoa bồ công anh', 'poppy': 'hoa anh túc', 'blue orchid': 'lan xanh', 'allium': 'hoa hành',
    'azure bluet': 'hoa azure bluet', 'oxeye daisy': 'hoa cúc mắt bò', 'cornflower': 'hoa ngô',
    'lily of the valley': 'hoa linh lan', 'lilac': 'hoa tử đinh hương', 'rose bush': 'bụi hồng',
    'peony': 'hoa mẫu đơn', 'sunflower': 'hoa hướng dương', 'torchflower': 'hoa đuốc', 'pitcher plant': 'cây bình',
    'pumpkin': 'bí ngô', 'melon': 'dưa hấu', 'beetroot': 'củ dền', 'potato': 'khoai tây', 'carrot': 'cà rốt',
    'cocoa beans': 'hạt ca cao', 'wheat': 'lúa mì', 'sugar cane': 'mía', 'apple': 'táo', 'bread': 'bánh mì',
    'repeater': 'bộ lặp redstone', 'comparator': 'bộ so sánh redstone', 'observer': 'bộ quan sát',
    'dispenser': 'máy phát', 'dropper': 'máy thả', 'lever': 'cần gạt', 'tripwire hook': 'móc dây vấp',
    'daylight detector': 'cảm biến ánh sáng ngày', 'target': 'bia', 'sculk sensor': 'cảm biến sculk',
    'sculk catalyst': 'chất xúc tác sculk', 'sculk shrieker': 'sculk gào thét', 'sculk': 'sculk',
    'lodestone': 'đá nam châm', 'item frame': 'khung vật phẩm', 'glow item frame': 'khung vật phẩm phát sáng',
    'grindstone': 'đá mài', 'lectern': 'bục sách', 'conduit': 'lõi biển', 'blast furnace': 'lò nung cao',
    'smoker': 'lò hun', 'cartography table': 'bàn bản đồ', 'fletching table': 'bàn làm cung tên',
    'smithing table': 'bàn rèn', 'crafting table': 'bàn chế tạo', 'brewing stand': 'giá pha chế',
    'enchanting table': 'bàn phù phép', 'stonecutter': 'máy cắt đá', 'loom': 'khung dệt',
    'composter': 'thùng ủ phân', 'cauldron': 'vạc', 'barrel': 'thùng', 'jukebox': 'máy hát đĩa',
    'respawn anchor': 'mỏ neo hồi sinh', 'bell': 'chuông', 'ladder': 'thang', 'scaffolding': 'giàn giáo',
    'cobweb': 'mạng nhện', 'decorated pot': 'bình trang trí', 'painting': 'bức tranh', 'flint': 'đá lửa',
    'disc fragment': 'mảnh đĩa nhạc', 'nautilus armor': 'giáp ốc anh vũ', 'nautilus shell': 'vỏ ốc anh vũ',
    'rabbit': 'thịt thỏ', 'beef': 'thịt bò', 'porkchop': 'thịt heo', 'chicken': 'thịt gà', 'mutton': 'thịt cừu',
    'cod': 'cá tuyết', 'salmon': 'cá hồi', 'tropical fish': 'cá nhiệt đới', 'pufferfish': 'cá nóc',
    'glow berries': 'quả phát sáng', 'spore blossom': 'hoa bào tử', 'azalea': 'cây đỗ quyên',
    'flowering azalea': 'cây đỗ quyên ra hoa', 'big dripleaf': 'lá nhỏ giọt lớn', 'small dripleaf': 'lá nhỏ giọt nhỏ',
    'hay block': 'bó rơm', 'bone block': 'khối xương', 'slime block': 'khối nhầy', 'honey block': 'khối mật ong',
    'honey bottle': 'chai mật ong', 'sweet berries': 'quả mọng ngọt', 'chorus fruit': 'quả chorus',
    'chorus flower': 'hoa chorus', 'chorus plant': 'cây chorus', 'popped chorus fruit': 'quả chorus nổ',
    'pointed dripstone': 'thạch nhũ nhọn', 'amethyst cluster': 'cụm thạch anh tím',
    'amethyst block': 'khối thạch anh tím', 'budding amethyst': 'thạch anh tím nảy mầm'
  });
  // san hô: 5 loại × (san hô, khối, quạt)
  [['tube', 'ống'], ['brain', 'não'], ['bubble', 'bong bóng'], ['fire', 'lửa'], ['horn', 'sừng']].forEach(function (c) {
    TT[c[0] + ' coral'] = ['san hô ' + c[1], 'n'];
    TT[c[0] + ' coral block'] = ['khối san hô ' + c[1], 'n'];
    TT[c[0] + ' coral fan'] = ['quạt san hô ' + c[1], 'n'];
    TT[c[0] + ' coral wall fan'] = ['quạt treo tường san hô ' + c[1], 'n'];
  });
  TT['raw'] = ['thô', 's'];
  delete TT['lantern'];
  addT('n', { 'lantern': 'đèn lồng' });
  // Phrase 'stained' bị bỏ qua (đã nằm trong "stained glass")
  TT['stained'] = ['', 's'];
  var WOODEN = { 'cầu thang': 1, 'bậc': 1, 'hàng rào': 1, 'cổng hàng rào': 1, 'cửa': 1, 'cửa sập': 1,
    'nút bấm': 1, 'bàn đạp áp lực': 1, 'biển': 1, 'biển treo': 1, 'thuyền': 1, 'ván gỗ': 0 };

  function capFirst(t) { return t.charAt(0).toUpperCase() + t.slice(1); }
  function viAuto(id) {
    var toks = shortId(id).split('_'), i = 0, parts = [];
    while (i < toks.length) {
      var hit = null, len = 0;
      for (var L = Math.min(4, toks.length - i); L >= 1; L--) {
        var ph = toks.slice(i, i + L).join(' ');
        if (TT[ph]) { hit = TT[ph]; len = L; break; }
      }
      if (hit) { parts.push({ vi: hit[0], k: hit[1] }); i += len; }
      else { parts.push({ vi: toks[i], k: 'r' }); i++; }
    }
    var nouns = [], mods = [], states = [], raws = [], woody = false;
    parts.forEach(function (p) { if (p.k === 'n' && WOODEN[p.vi]) woody = true; });
    parts.forEach(function (p) {
      if (!p.vi) return;
      if (p.k === 'n') nouns.push(p.vi);
      else if (p.k === 'w') mods.push((woody ? 'gỗ ' : '') + p.vi);
      else if (p.k === 'm') mods.push(p.vi);
      else if (p.k === 's') states.push(p.vi);
      else raws.push(/^\d+$/.test(p.vi) ? p.vi : capFirst(p.vi));
    });
    // "oak_planks": log/planks/wood đã có chữ "gỗ" nên bỏ "gỗ" thừa
    var ds = '';
    if (nouns.indexOf('quặng') !== -1 && nouns.indexOf('đá phiến sâu') !== -1) {
      nouns.splice(nouns.indexOf('đá phiến sâu'), 1); ds = 'đá phiến sâu';
    }
    var out = nouns.reverse().concat(mods, ds ? [ds] : [], states, raws).join(' ').replace(/\s+/g, ' ').trim();
    return out ? capFirst(out) : '';
  }


  var ENCH = {
    protection: 'Bảo vệ', fire_protection: 'Chống lửa', feather_falling: 'Rơi nhẹ', blast_protection: 'Chống nổ',
    projectile_protection: 'Chống đạn', respiration: 'Thở dưới nước', aqua_affinity: 'Thân thủy', thorns: 'Gai',
    depth_strider: 'Bơi nhanh', frost_walker: 'Bước băng', soul_speed: 'Tốc độ linh hồn', swift_sneak: 'Lén nhanh',
    sharpness: 'Sắc bén', smite: 'Tiêu diệt', bane_of_arthropods: 'Hại chân đốt', knockback: 'Đẩy lùi',
    fire_aspect: 'Tẩm lửa', looting: 'Cướp bóc', sweeping_edge: 'Quét', efficiency: 'Hiệu suất',
    silk_touch: 'Chạm lụa', unbreaking: 'Bền bỉ', fortune: 'May mắn', power: 'Sức mạnh', punch: 'Đấm',
    flame: 'Lửa (cung)', infinity: 'Vô hạn', luck_of_the_sea: 'Vận may biển', lure: 'Mồi nhử',
    loyalty: 'Trung thành', impaling: 'Đâm xuyên', riptide: 'Xung lực', channeling: 'Dẫn sét',
    multishot: 'Bắn nhiều tên', quick_charge: 'Nạp nhanh', piercing: 'Xuyên thấu', mending: 'Vá',
    binding_curse: 'Nguyền ràng buộc', vanishing_curse: 'Nguyền biến mất', density: 'Mật độ',
    breach: 'Xuyên giáp', lunge: 'Đâm tới', wind_burst: 'Gió bùng nổ'
  };
  var ROMAN = ['', 'I', 'II', 'III', 'IV', 'V', 'VI', 'VII', 'VIII', 'IX', 'X'];
  function enchText(enc) {
    return Object.keys(enc).map(function (k) {
      var lv = ROMAN[enc[k]] || enc[k];
      return (ENCH[shortId(k)] || pretty(k)) + ' ' + lv;
    }).join(', ');
  }

  function viName(id, given) {
    return given || VI[shortId(id)] || viAuto(id) || pretty(id);
  }

  /* ---------- Chuẩn hoá dữ liệu shop.json (nhiều dạng) ---------- */
  function collect(data) {
    var map = {};
    function rec(id) {
      if (!map[id]) map[id] = { id: id, name: '', cat: '', buy: null, sell: null };
      return map[id];
    }
    function applyObj(r, o, kind) {
      var b = num(pick(o, BUY_KEYS)), s = num(pick(o, SELL_KEYS));
      if (b !== null) r.buy = b;
      if (s !== null) r.sell = s;
      if (b === null && s === null && kind) {
        // object không có khoá giá rõ ràng
      }
      var c = str(pick(o, CAT_KEYS)); if (c && !r.cat) r.cat = c;
      var n = str(pick(o, NAME_KEYS)); if (n && !r.name) r.name = n;
    }
    function looksLikeRecord(o) {
      return o && typeof o === 'object' && !Array.isArray(o) &&
        (num(pick(o, BUY_KEYS)) !== null || num(pick(o, SELL_KEYS)) !== null);
    }
    function walk(node, ctx) {
      if (Array.isArray(node)) {
        node.forEach(function (el) {
          if (el && typeof el === 'object') {
            var sub = el.items || el.entries || el.products;
            var id = Array.isArray(sub) ? undefined : pick(el, ID_KEYS);
            if (typeof id === 'string') {
              var enc = (el.enchantments && typeof el.enchantments === 'object') ? el.enchantments : null;
              var rid = enc ? id + '#' + Object.keys(enc).sort().map(function (k) { return k + '=' + enc[k]; }).join(',') : id;
              var r = rec(rid);
              if (enc) { r.enc = enc; r.base = id; }
              if (ctx.cat && !r.cat) r.cat = ctx.cat;
              applyObj(r, el, ctx.kind);
              if (ctx.kind === 'sell' && r.sell === null && num(pick(el, ['value'])) !== null) r.sell = num(el.value);
            } else {
              var inner = el.items || el.entries || el.products;
              var cn = str(el.name) || str(el.title) || str(pick(el, CAT_KEYS));
              if (Array.isArray(inner)) walk(inner, { kind: ctx.kind, cat: ctx.cat || cn });
              else walk(el, ctx);
            }
          } else if (typeof el === 'string' && ctx.kind) {
            rec(el);
          }
        });
        return;
      }
      if (!node || typeof node !== 'object') return;

      var ownId = pick(node, ID_KEYS);
      if (typeof ownId === 'string' && looksLikeRecord(node)) {
        var r0 = rec(ownId);
        if (ctx.cat && !r0.cat) r0.cat = ctx.cat;
        applyObj(r0, node, ctx.kind);
        return;
      }

      Object.keys(node).forEach(function (k) {
        var v = node[k];
        var lk = k.toLowerCase();
        if (lk === 'buy' || lk === 'buyprices' || lk === 'buy_prices') {
          walk(v, { kind: 'buy', cat: ctx.cat }); return;
        }
        if (lk === 'sell' || lk === 'items' || lk === 'sellprices' || lk === 'sell_prices') {
          walk(v, { kind: ctx.kind || 'sell', cat: ctx.cat }); return;
        }
        if (lk === 'version' || lk === 'schema' || lk === 'schemaversion' || lk === 'meta') return;
        if (lk === 'categories' || lk === 'groups' || lk === 'danhmuc') {
          walk(v, ctx); return;
        }

        var n = num(v);
        if (n !== null) {                       // "minecraft:diamond": 120.5
          var r1 = rec(k);
          if (ctx.cat && !r1.cat) r1.cat = ctx.cat;
          if (ctx.kind === 'sell') r1.sell = n; else r1.buy = n;
          return;
        }
        if (looksLikeRecord(v)) {               // "minecraft:diamond": {buy:.., sell:..}
          var r2 = rec(k);
          if (ctx.cat && !r2.cat) r2.cat = ctx.cat;
          applyObj(r2, v, ctx.kind);
          return;
        }
        if (v && typeof v === 'object') {       // danh mục chứa vật phẩm
          var catName = str(v.name) || str(v.title) || k;
          var inner = Array.isArray(v) ? v : (v.items || v.entries || v.products || v);
          walk(inner, { kind: ctx.kind, cat: ctx.cat || catName });
        }
      });
    }
    walk(data, { kind: null, cat: '' });

    return Object.keys(map).map(function (id) {
      var r = map[id];
      var base = r.base || id;
      r.name = viName(base, r.name);
      if (r.enc) r.name += ': ' + enchText(r.enc);
      r.disp = base;
      r.key = strip(r.name + ' ' + base + (r.enc ? ' ' + Object.keys(r.enc).join(' ').replace(/_/g, ' ') : ''));
      return r;
    }).filter(function (r) { return r.buy !== null || r.sell !== null; });
  }

  if (typeof module !== 'undefined') module.exports = { collect: collect };
  if (typeof document === 'undefined') return;

  /* ---------- Giao diện ---------- */
  var root = document.getElementById('bang-gia');
  if (!root) return;
  var SRC = root.getAttribute('data-src') || 'shop.json';

  var css = '\
.rq-price{--bg:#151821;--bd:#2a2f3d;--tx:#e8eaf0;--mut:#9aa3b5;--ac:#5aa9ff;margin:1.2rem 0;color:var(--tx)}\
.rq-price *{box-sizing:border-box}\
.rq-bar{display:flex;flex-wrap:wrap;gap:.6rem;margin-bottom:.8rem}\
.rq-bar input,.rq-bar select{background:var(--bg);color:var(--tx);border:1px solid var(--bd);border-radius:8px;padding:.6rem .75rem;font:inherit;min-width:0}\
.rq-bar input{flex:1 1 220px}\
.rq-bar select{flex:0 1 200px}\
.rq-bar input:focus,.rq-bar select:focus{outline:2px solid var(--ac);outline-offset:0}\
.rq-count{color:var(--mut);font-size:.9rem;margin:.2rem 0 .6rem}\
.rq-wrap{overflow-x:auto;border:1px solid var(--bd);border-radius:10px}\
.rq-price table{width:100%;border-collapse:collapse;min-width:480px}\
.rq-price th,.rq-price td{padding:.6rem .8rem;text-align:left;border-bottom:1px solid var(--bd);vertical-align:middle}\
.rq-price th{background:#1b1f2b;color:var(--mut);font-weight:600;font-size:.85rem;white-space:nowrap}\
.rq-price tr:last-child td{border-bottom:0}\
.rq-price td.n,.rq-price th.n{text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}\
.rq-price .id{display:block;color:var(--mut);font-size:.78rem;font-family:ui-monospace,Consolas,monospace}\
.rq-price .cat{color:var(--mut);font-size:.85rem}\
.rq-price .buy{color:#ff9f6b}.rq-price .sell{color:#6bd68a}\
.rq-empty{padding:1.2rem;text-align:center;color:var(--mut)}';
  var st = document.createElement('style'); st.textContent = css; document.head.appendChild(st);

  root.className = (root.className + ' rq-price').trim();
  root.innerHTML =
    '<div class="rq-bar">' +
    '<input type="search" id="rq-q" placeholder="Tìm vật phẩm (VD: kim cương, bread...)" autocomplete="off" aria-label="Tìm vật phẩm">' +
    '<select id="rq-cat" aria-label="Danh mục"><option value="">Tất cả danh mục</option></select>' +
    '<select id="rq-sort" aria-label="Sắp xếp">' +
    '<option value="buy-desc">Giá mua: cao → thấp</option>' +
    '<option value="buy-asc">Giá mua: thấp → cao</option>' +
    '<option value="sell-desc">Giá bán: cao → thấp</option>' +
    '<option value="sell-asc">Giá bán: thấp → cao</option>' +
    '<option value="name-asc">Tên: A → Z</option>' +
    '<option value="name-desc">Tên: Z → A</option>' +
    '</select></div>' +
    '<div class="rq-count" id="rq-count">Đang tải bảng giá…</div>' +
    '<div class="rq-wrap"><table><thead><tr>' +
    '<th>Vật phẩm</th><th>Danh mục</th><th class="n">Giá mua (Point)</th><th class="n">Giá bán (Point)</th>' +
    '</tr></thead><tbody id="rq-body"></tbody></table></div>';

  var $q = root.querySelector('#rq-q'), $cat = root.querySelector('#rq-cat'),
      $sort = root.querySelector('#rq-sort'), $count = root.querySelector('#rq-count'),
      $body = root.querySelector('#rq-body');
  var rows = [];
  var fmt = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 6 });
  function money(v) { return v === null ? '—' : fmt.format(v); }

  function cmpNum(a, b, dir) {            // giá trống luôn xuống cuối
    if (a === null && b === null) return 0;
    if (a === null) return 1;
    if (b === null) return -1;
    return dir === 'asc' ? a - b : b - a;
  }

  function render() {
    var q = strip($q.value.trim()), c = $cat.value, parts = $sort.value.split('-');
    var field = parts[0], dir = parts[1];
    var list = rows.filter(function (r) {
      return (!c || r.cat === c) && (!q || r.key.indexOf(q) !== -1);
    });
    list.sort(function (a, b) {
      var d;
      if (field === 'name') {
        d = a.name.localeCompare(b.name, 'vi');
        return dir === 'asc' ? d : -d;
      }
      d = cmpNum(a[field], b[field], dir);
      return d !== 0 ? d : a.name.localeCompare(b.name, 'vi');
    });
    $count.textContent = 'Hiển thị ' + list.length + ' / ' + rows.length + ' vật phẩm';
    if (!list.length) {
      $body.innerHTML = '<tr><td colspan="4" class="rq-empty">Không tìm thấy vật phẩm nào.</td></tr>';
      return;
    }
    $body.innerHTML = list.map(function (r) {
      return '<tr><td>' + esc(r.name) + '<span class="id">' + esc(r.disp) + '</span></td>' +
        '<td class="cat">' + esc(r.cat || '—') + '</td>' +
        '<td class="n buy">' + money(r.buy) + '</td>' +
        '<td class="n sell">' + money(r.sell) + '</td></tr>';
    }).join('');
  }

  function init(data) {
    rows = collect(data);
    var cats = [];
    rows.forEach(function (r) { if (r.cat && cats.indexOf(r.cat) === -1) cats.push(r.cat); });
    cats.sort(function (a, b) { return a.localeCompare(b, 'vi'); });
    cats.forEach(function (c) {
      var o = document.createElement('option'); o.value = c; o.textContent = c; $cat.appendChild(o);
    });
    if (!cats.length) $cat.style.display = 'none';
    if (!rows.some(function (r) { return r.sell !== null; })) {
      $sort.querySelectorAll('option[value^="sell"]').forEach(function (o) { o.remove(); });
    }
    if (!rows.some(function (r) { return r.buy !== null; })) {
      $sort.querySelectorAll('option[value^="buy"]').forEach(function (o) { o.remove(); });
    }
    render();
  }

  var t;
  $q.addEventListener('input', function () { clearTimeout(t); t = setTimeout(render, 120); });
  $cat.addEventListener('change', render);
  $sort.addEventListener('change', render);

  fetch(SRC, { cache: 'no-cache' })
    .then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); })
    .then(init)
    .catch(function () {
      $count.textContent = 'Không tải được bảng giá (' + SRC + '). Kiểm tra file đã được đặt cùng thư mục với trang này chưa.';
    });
})();
