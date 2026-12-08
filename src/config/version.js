import releaseVersion from '../../VERSION?raw'

export const appVersion = import.meta.env.VITE_TOOLHELPER_VERSION?.trim() || releaseVersion.trim()
