// Initial data, cleaned up from the Google Keep "Lista de compras" note.
// Duplicates merged, spelling fixed, store hints from the notes turned into markets / preferred market.

export const CATEGORIES = [
  'Frutas e legumes',
  'Padaria',
  'Talho',
  'Laticínios e ovos',
  'Mercearia',
  'Massas',
  'Molhos e temperos',
  'Doces e snacks',
  'Bebidas',
  'Congelados',
  'Limpeza',
  'Higiene',
  'Animais',
  'Casa e bricolage',
  'Outros',
];

export const MARKETS = [
  { id: 'continente', name: 'Continente', short: 'CNT', color: '#E3262F', online: true },
  { id: 'pingodoce', name: 'Pingo Doce', short: 'PD', color: '#2E9E44', online: true },
  { id: 'auchan', name: 'Auchan', short: 'AUC', color: '#D6183F', online: true },
  { id: 'mercadona', name: 'Mercadona', short: 'MER', color: '#0F7A5A', online: false },
  { id: 'intermarche', name: 'Intermarché', short: 'ITM', color: '#C8102E', online: false },
  { id: 'wells', name: 'Wells', short: 'WEL', color: '#6B4BA8', online: false },
];

// [name, category, note?, markets?, preferred?]
const C = 'continente', P = 'pingodoce', M = 'mercadona', I = 'intermarche', W = 'wells';

const RAW = [
  // Frutas e legumes
  ['Tomate', 'Frutas e legumes'],
  ['Tomate biológico', 'Frutas e legumes', '', [C], C],
  ['Batata-doce', 'Frutas e legumes'],
  ['Alho descascado', 'Frutas e legumes'],
  // Padaria
  ['Pão brioche', 'Padaria'],
  ['Pão de hambúrguer', 'Padaria'],
  ['Tortilhas (wraps)', 'Padaria'],
  // Talho
  ['Carne', 'Talho'],
  ['Carne moída', 'Talho'],
  ['Hambúrguer', 'Talho'],
  ['Bacon', 'Talho'],
  ['Pepperoni', 'Talho'],
  ['Costela', 'Talho', '', [M], M],
  // Laticínios e ovos
  ['Leite', 'Laticínios e ovos', 'O mais barato'],
  ['Leite integral', 'Laticínios e ovos'],
  ['Leite condensado', 'Laticínios e ovos'],
  ['Nata', 'Laticínios e ovos'],
  ['Iogurte', 'Laticínios e ovos'],
  ['Manteiga', 'Laticínios e ovos', 'A mais barata por kg', [P], P],
  ['Ovos (M)', 'Laticínios e ovos'],
  ['Cream cheese', 'Laticínios e ovos'],
  ['Queijo fatiado', 'Laticínios e ovos'],
  ['Queijo flamengo', 'Laticínios e ovos'],
  ['Queijo mozzarella', 'Laticínios e ovos'],
  ['Queijo emmental', 'Laticínios e ovos'],
  ['Queijo processado', 'Laticínios e ovos'],
  ['Queijo da Márjory', 'Laticínios e ovos'],
  ['Grana Padano', 'Laticínios e ovos'],
  ['Roquefort ou gorgonzola', 'Laticínios e ovos', 'Só se abaixo de 2 € (normalmente marca Pingo Doce)', [P], P],
  // Mercearia
  ['Açúcar', 'Mercearia'],
  ['Açúcar amarelo', 'Mercearia'],
  ['Arroz', 'Mercearia'],
  ['Azeite', 'Mercearia'],
  ['Spray de azeite', 'Mercearia'],
  ['Azeitona', 'Mercearia', 'Sem caroço, sem pimentos', [P], P],
  ['Café', 'Mercearia', 'Intensidade 11 ou acima', [C], C],
  ['Cereal', 'Mercearia'],
  ['Barra de cereal', 'Mercearia', '', [M], M],
  ['Farinha de trigo', 'Mercearia'],
  ['Farinha de milho', 'Mercearia'],
  ['Farinha de mandioca', 'Mercearia'],
  ['Farinha de aveia', 'Mercearia'],
  ['Farinha Láctea', 'Mercearia'],
  ['Maizena', 'Mercearia'],
  ['Tapioca', 'Mercearia'],
  ['Cuscuz', 'Mercearia'],
  ['Fermento fresco', 'Mercearia'],
  ['Fermento seco', 'Mercearia'],
  ['Bicarbonato de sódio', 'Mercearia'],
  ['Chocolate em pó', 'Mercearia'],
  ['Sardinha em lata', 'Mercearia', 'Em óleo, sem tempero'],
  ['Proteína', 'Mercearia'],
  // Massas
  ['Esparguete', 'Massas'],
  ['Linguine', 'Massas'],
  ['Massa penne', 'Massas', '1 kg'],
  ['Massa espiral', 'Massas', '1 kg'],
  ['Massa de lasanha', 'Massas'],
  ['Massa folhada', 'Massas'],
  ['Massa da Márjory', 'Massas', '', [M], M],
  ['Massa recheada da Márjory', 'Massas'],
  // Molhos e temperos
  ['Ketchup', 'Molhos e temperos'],
  ['Molho barbecue', 'Molhos e temperos'],
  ['Molho de mostarda e mel', 'Molhos e temperos'],
  ['Molho de tomate', 'Molhos e temperos'],
  ['Molho de alho da Márjory', 'Molhos e temperos'],
  ['Orégano', 'Molhos e temperos'],
  ['Pimenta', 'Molhos e temperos', '', [P], P],
  ['Noz-moscada em pó', 'Molhos e temperos'],
  ['Sal dos Himalaias', 'Molhos e temperos'],
  // Doces e snacks
  ['Biscoito para o trabalho', 'Doces e snacks'],
  ['Biscoito de aveia', 'Doces e snacks', 'Só se estiver em promoção', [C], C],
  ['Chocolate branco', 'Doces e snacks'],
  ['Pipoca com manteiga', 'Doces e snacks'],
  ['Batata frita de batata-doce', 'Doces e snacks'],
  // Bebidas
  ['Guaraná', 'Bebidas'],
  ['Suco', 'Bebidas', '2 de cada'],
  ['Suco de uva', 'Bebidas'],
  ['Energético roxo Guapa', 'Bebidas', 'Lata pequena, 0,50 €'],
  ['Garrafa de água', 'Bebidas'],
  // Congelados
  ['Nuggets', 'Congelados'],
  ['Frango americano', 'Congelados'],
  ['Cordon bleu', 'Congelados'],
  ['Rolo primavera', 'Congelados'],
  ['Brócolos congelados', 'Congelados'],
  // Limpeza
  ['Água sanitária', 'Limpeza'],
  ['Lava-tudo', 'Limpeza'],
  ['Limpa-vidros', 'Limpeza'],
  ['Perborato', 'Limpeza'],
  ['Detergente da roupa ultra', 'Limpeza'],
  ['Detergente grande', 'Limpeza', '', [I], I],
  ['Amaciante', 'Limpeza'],
  ['Lenços apanha-cor', 'Limpeza'],
  ['Pastilhas da máquina da loiça', 'Limpeza'],
  ['Abrilhantador da máquina da loiça', 'Limpeza'],
  ['Sal da máquina da loiça', 'Limpeza'],
  ['Líquido de limpeza da máquina da loiça', 'Limpeza'],
  ['Esponja de cozinha', 'Limpeza'],
  ['Esfregão de aço', 'Limpeza'],
  ['Escova de aço', 'Limpeza'],
  ['Rolo de cozinha', 'Limpeza', 'Folha dupla, 28,8 m, embalagem laranja'],
  ['Papel higiénico', 'Limpeza'],
  ['Saco do lixo 100 L', 'Limpeza'],
  ['Saco do lixo pequeno preto', 'Limpeza'],
  ['Saco do lixo do móvel da cozinha', 'Limpeza'],
  ['Película aderente', 'Limpeza'],
  ['Líquido azul', 'Limpeza'],
  ['Spray 5 L', 'Limpeza'],
  ['Saco de compras', 'Limpeza', '0,50 €'],
  // Higiene
  ['Pasta de dentes', 'Higiene'],
  ['Pasta de dentes rosa', 'Higiene', '', [C], C],
  ['Cotonetes', 'Higiene'],
  ['Shampoo Herbal Essences', 'Higiene', 'XL ou XXL, se estiver em promoção'],
  ['Shampoo anticaspa', 'Higiene'],
  ['Espuma para o cabelo', 'Higiene'],
  ['Gel de barbear', 'Higiene'],
  ['Bandas depilatórias para buço', 'Higiene'],
  ['Desodorante', 'Higiene', '', [M], M],
  ['Desodorizante para os pés', 'Higiene'],
  ['Sabonete líquido', 'Higiene'],
  ['Sabonete líquido leite e mel', 'Higiene', '', [P], P],
  ['Sabonete em barra da Márjory', 'Higiene'],
  ['Lenços umedecidos de bebé', 'Higiene'],
  ['Máscara', 'Higiene'],
  ['Cortador de unhas', 'Higiene'],
  ['Fita branca hipoalergénica', 'Higiene', 'Para o piercing — wells.pt/fita-adesiva-hipoalergenica-5m-x-125cm-4838423.html', [W], W],
  ['Acetona', 'Higiene', '', [I], I],
  // Animais
  ['Ração das gatas', 'Animais'],
  ['Ração da Aura', 'Animais'],
  ['Saqueta das gatas', 'Animais'],
  ['Filtro das gatas', 'Animais'],
  ['Vitamina da Aura', 'Animais'],
  // Casa e bricolage
  ['Massa branca de lítio', 'Casa e bricolage'],
  ['Fita isolante', 'Casa e bricolage'],
  ['Fita-cola', 'Casa e bricolage'],
  ['WD-40', 'Casa e bricolage'],
  ['Álcool 100', 'Casa e bricolage'],
  ['Álcool 70 (garagem)', 'Casa e bricolage'],
  ['Filtro de água', 'Casa e bricolage'],
  ['Líquido de limpeza do carro', 'Casa e bricolage'],
  ['Anti-mosquito', 'Casa e bricolage'],
  ['Tesoura', 'Casa e bricolage'],
];

// Items that were still open (not ticked) in the Keep note.
const OPEN = new Set([
  'Massa branca de lítio', 'Fita isolante', 'Guaraná', 'Spray de azeite', 'Carne', 'Álcool 100',
  'Biscoito para o trabalho', 'Ketchup', 'Queijo fatiado', 'Pão brioche', 'Açúcar',
]);

export function nameKey(name) {
  return name
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, ' ')
    .trim();
}

export function seedItems() {
  const now = Date.now();
  return RAW.map(([name, category, note = '', markets = [], preferred = null], i) => ({
    id: `seed-${i}-${nameKey(name).replace(/ /g, '-')}`,
    name,
    nameKey: nameKey(name),
    category,
    note,
    qty: '',
    markets,
    preferred,
    products: {},
    onList: OPEN.has(name),
    inCart: false,
    addedAt: OPEN.has(name) ? now - i : 0,
    lastBought: 0,
    updatedAt: now,
  }));
}
