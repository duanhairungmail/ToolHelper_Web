import releaseVersion from '../../VERSION?raw'

export const appVersion = import.meta.env.VITE_TOOLHELPER_VERSION?.trim() || releaseVersion.trim()

// 按实际打包版本精确匹配；试打包版本没有说明时不能借用其他正式版的内容。
const notes = import.meta.glob('./release-notes/*.md', { query: '?raw', import: 'default', eager: true })
export const installedNotes = notes[`./release-notes/${appVersion}.md`]?.trim() || ''
