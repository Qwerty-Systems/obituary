import { Component, type ReactNode } from 'react'

/** Keeps the shell usable when one remote app fails to load. */
export default class RemoteBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() {
    return { failed: true }
  }
  render() {
    return this.state.failed ? <p className="error">This part of the app could not load. Refresh to try again.</p> : this.props.children
  }
}
