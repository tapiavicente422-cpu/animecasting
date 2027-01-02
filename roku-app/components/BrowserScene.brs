sub init()
    m.screen = m.top.findNode("browserImage")
    m.status = m.top.findNode("status")
    m.timer = m.top.findNode("refreshTimer")
    m.phoneIp = ""
    m.counter = 0
    m.requestPending = false

    m.screen.observeField("loadStatus", "onFrameStatus")
    m.timer.observeField("fire", "refreshFrame")
    m.timer.duration = 1.0
    m.timer.control = "start"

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
        m.requestPending = false
        m.status.text = "Conectando con " + m.phoneIp + "..."
        refreshFrame()
    end if
end sub

sub refreshFrame()
    if m.phoneIp = "" then
        m.status.text = "Abre Navegador Roku en el celular y pulsa CONECTAR CON ROKU."
        return
    end if

    ' No cambiar la URI mientras Roku sigue descargando la imagen anterior.
    ' Actualizarla antes cancelaba continuamente la carga del Poster.
    if m.requestPending then return

    m.counter = m.counter + 1
    m.requestPending = true
    m.status.text = "Recibiendo imagen del celular..."
    m.screen.uri = "http://" + m.phoneIp + ":8765/frame.jpg?t=" + StrI(m.counter)
end sub

sub onFrameStatus()
    state = m.screen.loadStatus

    if state = "ready" then
        m.requestPending = false
        m.status.text = "Conectado: " + m.phoneIp
    else if state = "failed" then
        m.requestPending = false
        m.status.text = "No se pudo cargar la imagen. Revisando conexion..."
    else if state = "loading" then
        m.status.text = "Cargando imagen desde " + m.phoneIp + "..."
    end if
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
