# lyrics:karaoke-ui

`com.mocharealm.accompanist.lyrics.ui` 的仓库内分支，来源：

- 上游：<https://github.com/cwuom/accompanist-lyrics-ui>
- 主仓库子模块指针：`d844e105bfb49104e1eabd03f700f26f492140e2`
- 许可：Apache-2.0（见同目录 `LICENSE`）

## 为什么放在仓库里

主仓库的 `np-submodule/accompanist-lyrics-ui` 是未初始化的子模块目录，文件不在主仓库版本控制内，
直接改那里的源码不会随主仓库提交和推送。需要在渲染层加效果时，改这份仓库内分支。

## 与上游的差异

- `KaraokeLineText.kt` / `LyricsLayoutCalculator.kt` / `KaraokeLyricsView.kt`：新增「当前字跳动 + 发光」
  （`KaraokeCharEmphasisSpec`），逐字歌词里正在演唱的字放大上浮并带发光，演唱结束后回落。

升级上游时，先覆盖本目录，再重新套用上述差异。
