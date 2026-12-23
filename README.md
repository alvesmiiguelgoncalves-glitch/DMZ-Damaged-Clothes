# DMZ: Damaged Clothes

Mod para o **DragonMine Z 2.2** (Forge 1.20.1). A roupa vai rasgando conforme perde durabilidade, **pixel a pixel**: cada pixel troca de uma vez de um estagio para o proximo (sem cor intermediaria).

- Hoje: **Goku gi** (`goku_gi`), 11 estagios em `assets/dmz_damaged_clothes/textures/damaged/goku_gi/00.png` a `10.png` (00 = inteira, 10 = mais destruida). Cada PNG traz as layers 1 e 2 juntas; o mod separa pelas mascaras originais do DMZ.
- Mais roupas: crie `textures/damaged/<id da roupa no DMZ>/00.png ...` (so texturas, sem codigo). O id e o nome da textura sem `_layer1.png`.
- Como funciona: mixin em `ArmorTextureResolver.resolve` (o DMZ passa o item, entao a durabilidade e conhecida). Entre dois estagios sao geradas texturas de 8 passos, na primeira vez que aparecem.
- A roupa so rasga se o item perde durabilidade. O estagio 00 e a sua textura (nao a original do DMZ).
- Compatibilidade com o DMZ-Better-Visual-Forms (2.18.0+): o BVF le a roupa rasgada e a converte para a forma atual (SSJ, God, Blue, SSJ4 sem camisa...), usando as texturas do pack de formas. Sem o BVF a roupa rasgada aparece sempre nas cores normais.

Instalar: suba a pasta num repositorio do GitHub, rode o workflow **Build** (aba Actions) e coloque o `.jar` em `mods`, junto com o DragonMine Z 2.2.

Ainda nao foi compilado nem testado no jogo.

## Armadura de teste

Aba criativa "DMZ: Damaged Clothes": Gi de Teste (cima, calca, botas) com **200 de durabilidade**, texturas do `goku_gi`. Para ver rasgar sem apanhar: `/give @s dmz_damaged_clothes:test_gi_chestplate{Damage:150}`. Conserta com barra de ferro na bigorna.

## Particulas

Quando um pedaco da roupa rasga, cada pixel que muda solta um pedacinho (1 a 3 pixels, cai balancando como folha) na cor dele e na regiao do corpo onde ele estava. So solta quando a MESMA peca piora enquanto e vista; equipar uma peca ja rasgada nao solta nada. Config: `config/dmz_damaged_clothes-client.toml` (`particles`, `maxParticlesPerChange`).

## Ordem em que os pixels trocam (`order.json`)

Opcional, em `textures/damaged/<roupa>/order.json`. Sem o arquivo, cada rasgo abre **do centro para fora** (centro = media dos pixels que mudam naquela fase).

```json
{
  "default": { "mode": "center_out", "bias": 0.85 },
  "transitions": {
    "3": { "mode": "top_down" },
    "7": { "mode": "left_right", "bias": 0.6 },
    "9": { "mode": "center_out", "origin": [-4, 20, 0] }
  }
}
```

- `"3"` = a transicao da fase 03 para a 04.
- Modos: `center_out`, `edge_in`, `top_down`, `bottom_up`, `left_right` / `right_left` (esquerda/direita do JOGADOR), `front_back`, `back_front`, `random`.
- `bias` (0 a 1): quanto a ordem manda; o resto e ruido, para nao ficar uma linha reta.
- `origin` [lateral (+ = direita), altura (0 = pes), frente (+ = para onde ele olha)] em pixels do corpo: ponto de partida do `center_out`/`edge_in`.

Ainda nao foi compilado nem testado no jogo.
