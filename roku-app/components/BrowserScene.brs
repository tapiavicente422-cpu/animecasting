sub init()
    m.screen = m.top.findNode("browserImage")
    m.status = m.top.findNode("status")
    m.timer = m.top.findNode("refreshTimer")
    m.phoneIp = ""
    m.counter = 0
    m.timer.observeField("fire", "refreshFrame")
    m.timer.control = "start"
    m.timer.duration = 0.65
    m.status.text = "Conectando al navegador del celular..."
    m.top.observeField("launchArgs", "onLaunchArgs")
    if m.top.launchArgs <> invalid then setPhone(m.top.launchArgs)
end sub

sub onLaunchArgs()
    if m.top.launchArgs <> invalid then setPhone(m.top.launchArgs)
end sub

sub setPhone(args as Object)
    if args <> invalid and args.DoesExist("phoneIp") then
        m.phoneIp = args.phoneIp
        m.status.text = "Navegador del celular: " + m.phoneIp
        refreshFrame()
    end if
end sub

sub refreshFrame()
    if m.phoneIp = "" then
        m.status.text = "Abre Navegador Roku en el celular y pulsa CONECTAR CON ROKU."
        return
    end if
    m.counter = m.counter + 1
    m.screen.uri = "http://" + m.phoneIp + ":8765/frame.jpg?t=" + StrI(m.counter)
end sub

sub sendControl(key as String)
    if m.phoneIp = "" then return
    transfer = CreateObject("roUrlTransfer")
    transfer.SetUrl("http://" + m.phoneIp + ":8765/control?key=" + key)
    transfer.GetToString()
end sub

function onKeyEvent(key as String, press as Boolean) as Boolean
    if not press then return true
    if key = "up" or key = "down" or key = "left" or key = "right" or key = "select" or key = "back"
        sendControl(key)
        return true
    end if
    return false
end function
